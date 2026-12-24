package com.sconnect.simulation.service;

import com.sconnect.simulation.config.SimulationProperties;
import com.sconnect.simulation.model.SimulationContracts.DiagramReference;
import com.sconnect.simulation.model.SimulationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * File-system backed SharedStorage. All keys are relative paths with '/' separators,
 * no leading '/', no '..', no '\\' and no URL-encoded bypasses (contract §8.1).
 */
@Service
public class SharedStorageService {

    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9-]{0,63}");

    private final Path root;

    @Autowired
    public SharedStorageService(SimulationProperties properties) {
        this(Path.of(properties.getStorageDir()));
    }

    public SharedStorageService(Path root) {
        this.root = root.toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.root);
        } catch (IOException e) {
            throw new UncheckedIOException("Unable to create storage root " + this.root, e);
        }
    }

    public Path root() {
        return root;
    }

    public static void validateObjectKey(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            throw invalidKey("objectKey must not be blank");
        }
        if (objectKey.startsWith("/") || objectKey.contains("\\") || objectKey.contains("%")
                || objectKey.contains("..") || objectKey.indexOf('\0') >= 0) {
            throw invalidKey("objectKey contains forbidden path characters");
        }
        String[] segments = objectKey.split("/", -1);
        for (String segment : segments) {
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

    /**
     * Reads an object and, when {@code expectedSha256} is provided, verifies the SHA-256 digest.
     */
    public byte[] read(String objectKey, String expectedSha256) {
        Path path = resolve(objectKey);
        if (!Files.isRegularFile(path)) {
            throw new SimulationException("SIM-404-003",
                    "Shared storage object not found",
                    false,
                    "INTERNAL_ERROR",
                    Map.of("objectKey", objectKey));
        }
        try {
            byte[] bytes = Files.readAllBytes(path);
            if (expectedSha256 != null) {
                String actual = sha256Hex(bytes);
                if (!actual.equalsIgnoreCase(expectedSha256)) {
                    throw new SimulationException("SIM-400-003",
                            "Model file SHA-256 mismatch",
                            false,
                            "INVALID_MODEL",
                            Map.of("objectKey", objectKey));
                }
            }
            return bytes;
        } catch (IOException e) {
            throw new SimulationException("SIM-500-001",
                    "Shared storage read failed",
                    true,
                    "INTERNAL_ERROR",
                    Map.of("objectKey", objectKey));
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
            throw new SimulationException("SIM-500-001",
                    "Shared storage write failed",
                    true,
                    "INTERNAL_ERROR",
                    Map.of("objectKey", objectKey));
        }
    }

    public ResultWrite writeResult(String taskId, byte[] content) {
        if (taskId == null || !SAFE_ID.matcher(taskId).matches()) {
            throw invalidKey("taskId is not a safe identifier");
        }
        String objectKey = "simulation/results/" + taskId + "/result.json";
        write(objectKey, content);
        return new ResultWrite(objectKey, sha256Hex(content), content.length);
    }

    /**
     * Atomically stores a validated SVG at the frozen shared-storage diagram path:
     * {@code simulation/results/{taskId}/diagram-sld.svg} (SLD) or
     * {@code simulation/results/{taskId}/diagram-nad.svg} (NAD).
     */
    public DiagramReference writeDiagram(UUID taskId, String diagramType, byte[] svgBytes) {
        if (taskId == null) {
            throw invalidKey("taskId is required");
        }
        String type = diagramType == null || diagramType.isBlank() ? "SLD" : diagramType.trim();
        String fileName;
        if ("SLD".equals(type)) {
            fileName = "diagram-sld.svg";
        } else if ("NAD".equals(type)) {
            fileName = "diagram-nad.svg";
        } else {
            throw new SimulationException("SIM-400-001",
                    "Unsupported diagramType: " + diagramType,
                    false,
                    "INVALID_MODEL",
                    Map.of("field", "diagramType", "rejectedValue", String.valueOf(diagramType), "expected", "SLD or NAD"));
        }
        if (svgBytes == null || svgBytes.length == 0) {
            throw invalidKey("diagram content must not be empty");
        }
        String taskIdText = taskId.toString();
        if (!SAFE_ID.matcher(taskIdText).matches()) {
            throw invalidKey("taskId is not a safe identifier");
        }
        String objectKey = "simulation/results/" + taskIdText + "/" + fileName;
        write(objectKey, svgBytes);
        return new DiagramReference(type, objectKey, sha256Hex(svgBytes));
    }

    public static String sha256Hex(byte[] data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private static SimulationException invalidKey(String message) {
        return new SimulationException("SIM-400-003", message, false, "INVALID_MODEL", Map.of());
    }

    public record ResultWrite(String objectKey, String sha256, long sizeBytes) {
    }
}
