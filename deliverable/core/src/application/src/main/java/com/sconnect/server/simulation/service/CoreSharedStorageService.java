// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.queue.util.ScCoreComponent;
import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.model.CoreSimulationContracts.DiagramType;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorCode;
import com.sconnect.server.simulation.model.CoreSimulationException;
import jakarta.annotation.PreDestroy;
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
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Shared simulation object storage.
 *
 * <p>In cluster mode ({@code SC_SIM_CLUSTER_ENABLED=true}) model, result, diagram and custom-model
 * objects live in Redis AOF under their frozen {@code objectKey} strings with raw binary values,
 * identical to {@code simulation-service} {@code SharedStorageService}; the shared directory is
 * disabled and Redis failures fail closed ({@code SIM-503-001}) without local fallback. In
 * single-node mode the legacy file-system layout under {@code simulation/models/...} and
 * {@code simulation/results/...} is preserved. Every key is validated against {@code ..},
 * absolute paths, backslashes and URL-encoded bypasses before use.</p>
 */
@ScCoreComponent
@Service
public class CoreSharedStorageService {

    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9-]{0,63}");

    private final Path root;
    private final SimulationSharedRedisClient redis;
    private final boolean clusterEnabled;

    @Autowired
    public CoreSharedStorageService(CoreSimulationProperties properties) {
        this(properties, System.getenv());
    }

    public CoreSharedStorageService(CoreSimulationProperties properties, Map<String, String> env) {
        Map<String, String> environment = env == null ? Map.of() : env;
        String flag = environment.get(SimulationSharedRedisClient.ENV_CLUSTER_ENABLED);
        if (isBlank(flag)) {
            flag = System.getenv(SimulationSharedRedisClient.ENV_CLUSTER_ENABLED);
        }
        if (isBlank(flag)) {
            flag = System.getProperty(SimulationSharedRedisClient.ENV_CLUSTER_ENABLED);
        }
        boolean cluster = SimulationSharedRedisClient.isTruthy(flag)
                || (properties != null && properties.isClusterEnabled());
        this.clusterEnabled = cluster;
        if (cluster) {
            this.root = null;
            this.redis = new SimulationSharedRedisClient(clusterEnv(properties, environment));
        } else {
            this.root = initRoot(Path.of(properties.getStorageDir()));
            this.redis = null;
        }
    }

    public CoreSharedStorageService(Path root) {
        this.clusterEnabled = false;
        this.redis = null;
        this.root = initRoot(root);
    }

    public CoreSharedStorageService(Path root, SimulationSharedRedisClient redis, boolean clusterEnabled) {
        this.clusterEnabled = clusterEnabled;
        this.redis = redis;
        this.root = clusterEnabled ? null : initRoot(root);
    }

    private static Map<String, String> clusterEnv(CoreSimulationProperties properties, Map<String, String> env) {
        Map<String, String> effective = new HashMap<>(env);
        String host = env.get(SimulationSharedRedisClient.ENV_REDIS_HOST);
        if (isBlank(host)) {
            host = System.getProperty(SimulationSharedRedisClient.ENV_REDIS_HOST);
        }
        if (isBlank(host) && properties != null) {
            host = properties.getRedisHost();
        }
        if (isBlank(host)) {
            host = SimulationSharedRedisClient.DEFAULT_REDIS_HOST;
        }
        effective.put(SimulationSharedRedisClient.ENV_REDIS_HOST, host.trim());
        String port = env.get(SimulationSharedRedisClient.ENV_REDIS_PORT);
        if (isBlank(port)) {
            port = System.getProperty(SimulationSharedRedisClient.ENV_REDIS_PORT);
        }
        if (isBlank(port) && properties != null && properties.getRedisPort() > 0) {
            port = Integer.toString(properties.getRedisPort());
        }
        if (!isBlank(port)) {
            effective.put(SimulationSharedRedisClient.ENV_REDIS_PORT, port.trim());
        }
        String timeout = env.get(SimulationSharedRedisClient.ENV_REDIS_TIMEOUT_MS);
        if (isBlank(timeout)) {
            timeout = System.getProperty(SimulationSharedRedisClient.ENV_REDIS_TIMEOUT_MS);
        }
        if (isBlank(timeout) && properties != null && properties.getRedisTimeoutMs() > 0) {
            timeout = Integer.toString(properties.getRedisTimeoutMs());
        }
        if (!isBlank(timeout)) {
            effective.put(SimulationSharedRedisClient.ENV_REDIS_TIMEOUT_MS, timeout.trim());
        }
        return effective;
    }

    private static Path initRoot(Path root) {
        Path normalized = root.toAbsolutePath().normalize();
        try {
            Files.createDirectories(normalized);
        } catch (IOException e) {
            throw new UncheckedIOException("Unable to create simulation storage root " + normalized, e);
        }
        return normalized;
    }

    public Path root() {
        if (clusterEnabled) {
            throw CoreSimulationException.internalError("Shared directory is disabled in cluster mode");
        }
        return root;
    }

    public boolean isClusterMode() {
        return clusterEnabled;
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
        if (clusterEnabled) {
            throw CoreSimulationException.internalError("Shared directory is disabled in cluster mode");
        }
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
        delete(objectKey);
    }

    public boolean delete(String objectKey) {
        validateObjectKey(objectKey);
        if (clusterEnabled) {
            try {
                return requireRedis().delete(objectKey);
            } catch (RuntimeException e) {
                throw failClosed(objectKey);
            }
        }
        Path target = resolve(objectKey);
        try {
            return Files.deleteIfExists(target);
        } catch (IOException e) {
            throw CoreSimulationException.internalError("Failed to delete simulation object " + objectKey);
        }
    }

    public void write(String objectKey, byte[] content) {
        validateObjectKey(objectKey);
        if (content == null) {
            throw CoreSimulationException.internalError("Simulation object content is missing");
        }
        if (clusterEnabled) {
            try {
                requireRedis().setBytes(objectKey, content);
            } catch (RuntimeException e) {
                throw failClosed(objectKey);
            }
            return;
        }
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
        if (clusterEnabled) {
            Optional<byte[]> bytes = readBytes(objectKey);
            if (bytes.isEmpty()) {
                throw CoreSimulationException.resultNotFound(taskId);
            }
            return bytes.get();
        }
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
     * by {@link #validateObjectKey(String)}; a missing object yields {@link Optional#empty()} so the
     * caller decides between 404 and other outcomes, while Redis failures fail closed.
     */
    public Optional<byte[]> readBytes(String objectKey) {
        validateObjectKey(objectKey);
        if (clusterEnabled) {
            try {
                return Optional.ofNullable(requireRedis().getBytes(objectKey));
            } catch (RuntimeException e) {
                throw failClosed(objectKey);
            }
        }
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

    public boolean exists(String objectKey) {
        validateObjectKey(objectKey);
        if (clusterEnabled) {
            try {
                return requireRedis().exists(objectKey);
            } catch (RuntimeException e) {
                throw failClosed(objectKey);
            }
        }
        return Files.isRegularFile(resolve(objectKey));
    }

    public static String sha256Hex(byte[] data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private SimulationSharedRedisClient requireRedis() {
        if (redis == null || !redis.isEnabled()) {
            throw new IllegalStateException("sim-redis is not configured");
        }
        return redis;
    }

    private static CoreSimulationException failClosed(String objectKey) {
        return new CoreSimulationException(SimulationErrorCode.SERVICE_UNAVAILABLE,
                "Shared object storage unavailable",
                true,
                Map.of("objectKey", String.valueOf(objectKey)));
    }

    private static CoreSimulationException invalidKey(String message) {
        return CoreSimulationException.badRequest(message, "objectKey", null, "safe relative object key");
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    @PreDestroy
    public void close() {
        if (redis != null) {
            redis.close();
        }
    }

    public record StoredModel(String objectKey, String sha256, long sizeBytes) {
    }
}
