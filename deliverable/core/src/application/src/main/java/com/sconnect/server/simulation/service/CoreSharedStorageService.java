// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.model.CoreSimulationContracts.DiagramType;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorCode;
import com.sconnect.server.simulation.model.CoreSimulationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * File-system view of the shared storage volume. Model objects live under
 * {@code simulation/models/{tenantId}/{modelId}/model.xiidm} and results are read from
 * {@code simulation/results/{taskId}/result.json}. Every key is validated against {@code ..},
 * absolute paths, backslashes and URL-encoded bypasses before it is resolved under the root.
 */
@Service
public class CoreSharedStorageService {

    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9-]{0,63}");

    private final Path root;

    @Autowired
    public CoreSharedStorageService(CoreSimulationProperties properties) {
        this(Path.of(properties.getStorageDir()));
    }

    public CoreSharedStorageService(Path root) {
        this.root = root.toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.root);
        } catch (IOException e) {
            throw new UncheckedIOException("Unable to create simulation storage root " + this.root, e);
        }
    }

    public Path root() {
        return root;
    }

    public static String modelObjectKey(UUID tenantId, UUID modelId) {
        return modelObjectKey(tenantId, modelId, "XIIDM");
    }

    public static String modelObjectKey(UUID tenantId, UUID modelId, String format) {
        if (tenantId == null || modelId == null) {
            throw CoreSimulationException.badRequest("tenantId and modelId are required", "modelId", null, "UUID");
        }
        return "simulation/models/" + tenantId + "/" + modelId + "/model." + extensionForFormat(format);
    }

    private static String extensionForFormat(String format) {
        String normalized = format == null ? "" : format.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "XIIDM" -> "xiidm";
            case "IEEE_CDF", "CDF" -> "cdf";
            case "MATPOWER", "M" -> "m";
            default -> throw new CoreSimulationException(SimulationErrorCode.UNSUPPORTED_MODEL_FORMAT,
                    "Unsupported model format", Map.of("field", "format"));
        };
    }

    public static String resultObjectKey(String taskId) {
        if (taskId == null || !SAFE_ID.matcher(taskId).matches()) {
            throw CoreSimulationException.badRequest("taskId is not a safe identifier",
                    "taskId", taskId, "UUID");
        }
        return "simulation/results/" + taskId + "/result.json";
    }

    /**
     * Frozen diagram key layout (contract §8.1): {@code simulation/results/{taskId}/diagram-sld.svg}
     * for {@code SLD} and {@code simulation/results/{taskId}/diagram-nad.svg} for {@code NAD}.
     * {@code null} defaults to {@code SLD} (AC-10-1/AC-10-2).
     */
    public static String diagramObjectKey(String taskId, DiagramType type) {
        if (taskId == null || !SAFE_ID.matcher(taskId).matches()) {
            throw CoreSimulationException.badRequest("taskId is not a safe identifier",
                    "taskId", taskId, "UUID");
        }
        DiagramType effective = type == null ? DiagramType.SLD : type;
        String fileName = effective == DiagramType.NAD ? "diagram-nad.svg" : "diagram-sld.svg";
        return "simulation/results/" + taskId + "/" + fileName;
    }

    public static void validateObjectKey(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            throw invalidKey("objectKey must not be blank");
        }
        if (objectKey.startsWith("/") || objectKey.contains("\\") || objectKey.contains("%")
                || objectKey.contains("..") || objectKey.indexOf('\0') >= 0) {
            throw invalidKey("objectKey contains forbidden path characters");
        }
        for (String segment : objectKey.split("/", -1)) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                throw invalidKey("objectKey contains an illegal path segment");
            }
        }
    }

    public Path resolve(String objectKey) {
        validateObjectKey(objectKey);
        Path resolved = root.resolve(objectKey).normalize();
        if (!resolved.startsWith(root)) {
            throw invalidKey("objectKey escapes the storage root");
        }
        return resolved;
    }

    public StoredModel writeModel(UUID tenantId, UUID modelId, byte[] content) {
        return writeModel(tenantId, modelId, "XIIDM", content);
    }

    public StoredModel writeModel(UUID tenantId, UUID modelId, String format, byte[] bytes) {
        if (bytes == null) {
            throw CoreSimulationException.invalidModelFile("Model content is missing", modelId);
        }
        String objectKey = modelObjectKey(tenantId, modelId, format);
        write(objectKey, bytes);
        return new StoredModel(objectKey, sha256Hex(bytes), bytes.length);
    }

    public void deleteObject(String objectKey) {
        Path target = resolve(objectKey);
        try {
            Files.deleteIfExists(target);
        } catch (IOException e) {
            throw CoreSimulationException.internalError("Failed to delete simulation object " + objectKey);
        }
    }

    public void write(String objectKey, byte[] content) {
        Path target = resolve(objectKey);
        Path parent = target.getParent();
        try {
            Files.createDirectories(parent);
            Path tmp = Files.createTempFile(parent, ".tmp-", ".part");
            try {
                Files.write(tmp, content);
                try {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException atomicFailure) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            throw CoreSimulationException.internalError("Failed to persist simulation object " + objectKey);
        }
    }

    public byte[] readResult(String taskId) {
        String objectKey = resultObjectKey(taskId);
        Path path = resolve(objectKey);
        if (!Files.isRegularFile(path)) {
            throw CoreSimulationException.resultNotFound(taskId);
        }
        try {
            return Files.readAllBytes(path);
        } catch (IOException e) {
            throw CoreSimulationException.internalError("Failed to read simulation result " + taskId);
        }
    }

    public String readResultText(String taskId) {
        return new String(readResult(taskId), StandardCharsets.UTF_8);
    }

    /**
     * Reads an optional shared-storage object (e.g. a generated SVG diagram). The key is validated
     * by {@link #resolve(String)} (no {@code ..}, no leading {@code /}, no root escape); a missing
     * file yields {@link Optional#empty()} so the caller decides between 404 and other outcomes.
     */
    public Optional<byte[]> readBytes(String objectKey) {
        Path path = resolve(objectKey);
        if (!Files.isRegularFile(path)) {
            return Optional.empty();
        }
        try {
            return Optional.of(Files.readAllBytes(path));
        } catch (IOException e) {
            throw CoreSimulationException.internalError("Failed to read simulation object " + objectKey);
        }
    }

    public Optional<byte[]> readDiagram(String objectKey) {
        return readBytes(objectKey);
    }

    public static String sha256Hex(byte[] data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private static CoreSimulationException invalidKey(String message) {
        return CoreSimulationException.badRequest(message, "objectKey", null, "safe relative object key");
    }

    public record StoredModel(String objectKey, String sha256, long sizeBytes) {
    }
}
