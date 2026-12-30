package com.sconnect.simulation.service;

import com.sconnect.simulation.config.SimulationProperties;
import com.sconnect.simulation.model.SimulationContracts.DiagramReference;
import com.sconnect.simulation.model.SimulationException;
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
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * SharedStorage backed by Redis AOF binary objects in cluster mode
 * ({@code SC_SIM_CLUSTER_ENABLED=true}) and by the local file-system in single-node mode.
 *
 * <p>Object keys are the frozen relative {@code objectKey} strings (UTF-8) and values are raw
 * binary bytes, identical to {@code CoreSharedStorageService} in the core module. Every key is
 * validated against {@code ..}, absolute paths, backslashes and URL-encoded bypasses. In cluster
 * mode the shared directory is disabled and Redis failures fail closed with {@code SIM-503-001};
 * there is never a fallback to local files.</p>
 */
@Service
public class SharedStorageService {

    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9-]{0,63}");

    private final Path root;
    private final SimulationRedisClient redis;
    private final boolean clusterEnabled;

    @Autowired
    public SharedStorageService(SimulationProperties properties) {
        this(properties, System.getenv());
    }

    public SharedStorageService(SimulationProperties properties, Map<String, String> env) {
        Map<String, String> environment = env == null ? Map.of() : env;
        String flag = environment.get(SimulationRedisClient.ENV_CLUSTER_ENABLED);
        if (isBlank(flag)) {
            flag = System.getProperty(SimulationRedisClient.ENV_CLUSTER_ENABLED);
        }
        boolean cluster = SimulationRedisClient.isTruthy(flag)
                || (properties != null && properties.isClusterEnabled());
        this.clusterEnabled = cluster;
        if (cluster) {
            this.root = null;
            this.redis = new SimulationRedisClient(clusterEnv(properties, environment));
        } else {
            this.root = initRoot(Path.of(properties.getStorageDir()));
            this.redis = null;
        }
    }

    public SharedStorageService(Path root) {
        this.clusterEnabled = false;
        this.redis = null;
        this.root = initRoot(root);
    }

    public SharedStorageService(Path root, SimulationRedisClient redis, boolean clusterEnabled) {
        this.clusterEnabled = clusterEnabled;
        this.redis = redis;
        this.root = clusterEnabled ? null : initRoot(root);
    }

    private static Map<String, String> clusterEnv(SimulationProperties properties, Map<String, String> env) {
        Map<String, String> effective = new HashMap<>(env);
        String host = env.get(SimulationRedisClient.ENV_REDIS_HOST);
        if (isBlank(host)) {
            host = System.getProperty(SimulationRedisClient.ENV_REDIS_HOST);
        }
        if (isBlank(host) && properties != null) {
            host = properties.getRedisHost();
        }
        if (isBlank(host)) {
            host = SimulationRedisClient.DEFAULT_REDIS_HOST;
        }
        effective.put(SimulationRedisClient.ENV_REDIS_HOST, host.trim());
        String port = env.get(SimulationRedisClient.ENV_REDIS_PORT);
        if (isBlank(port)) {
            port = System.getProperty(SimulationRedisClient.ENV_REDIS_PORT);
        }
        if (isBlank(port) && properties != null && properties.getRedisPort() > 0) {
            port = Integer.toString(properties.getRedisPort());
        }
        if (!isBlank(port)) {
            effective.put(SimulationRedisClient.ENV_REDIS_PORT, port.trim());
        }
        String timeout = env.get(SimulationRedisClient.ENV_REDIS_TIMEOUT_MS);
        if (isBlank(timeout)) {
            timeout = System.getProperty(SimulationRedisClient.ENV_REDIS_TIMEOUT_MS);
        }
        if (isBlank(timeout) && properties != null && properties.getRedisTimeoutMs() > 0) {
            timeout = Integer.toString(properties.getRedisTimeoutMs());
        }
        if (!isBlank(timeout)) {
            effective.put(SimulationRedisClient.ENV_REDIS_TIMEOUT_MS, timeout.trim());
        }
        return effective;
    }

    private static Path initRoot(Path root) {
        Path normalized = root.toAbsolutePath().normalize();
        try {
            Files.createDirectories(normalized);
        } catch (IOException e) {
            throw new UncheckedIOException("Unable to create storage root " + normalized, e);
        }
        return normalized;
    }

    public Path root() {
        if (clusterEnabled) {
            throw new SimulationException("SIM-500-001",
                    "Shared directory is disabled in cluster mode",
                    false,
                    "INTERNAL_ERROR",
                    Map.of());
        }
        return root;
    }

    public boolean isClusterMode() {
        return clusterEnabled;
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
        if (clusterEnabled) {
            throw new SimulationException("SIM-500-001",
                    "Shared directory is disabled in cluster mode",
                    false,
                    "INTERNAL_ERROR",
                    Map.of());
        }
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
        validateObjectKey(objectKey);
        byte[] bytes;
        if (clusterEnabled) {
            bytes = redisGet(objectKey);
            if (bytes == null) {
                throw new SimulationException("SIM-404-003",
                        "Shared storage object not found",
                        false,
                        "INTERNAL_ERROR",
                        Map.of("objectKey", objectKey));
            }
        } else {
            Path path = resolve(objectKey);
            if (!Files.isRegularFile(path)) {
                throw new SimulationException("SIM-404-003",
                        "Shared storage object not found",
                        false,
                        "INTERNAL_ERROR",
                        Map.of("objectKey", objectKey));
            }
            try {
                bytes = Files.readAllBytes(path);
            } catch (IOException e) {
                throw new SimulationException("SIM-500-001",
                        "Shared storage read failed",
                        true,
                        "INTERNAL_ERROR",
                        Map.of("objectKey", objectKey));
            }
        }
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
    }

    /**
     * Optional binary read used by diagram/SVG and custom-model validation paths.
     * Missing objects yield {@link Optional#empty()}; Redis failures fail closed.
     */
    public Optional<byte[]> readOptional(String objectKey) {
        validateObjectKey(objectKey);
        if (clusterEnabled) {
            return Optional.ofNullable(redisGet(objectKey));
        }
        Path path = resolve(objectKey);
        if (!Files.isRegularFile(path)) {
            return Optional.empty();
        }
        try {
            return Optional.of(Files.readAllBytes(path));
        } catch (IOException e) {
            throw new SimulationException("SIM-500-001",
                    "Shared storage read failed",
                    true,
                    "INTERNAL_ERROR",
                    Map.of("objectKey", objectKey));
        }
    }

    public Optional<byte[]> readBytes(String objectKey) {
        return readOptional(objectKey);
    }

    public boolean exists(String objectKey) {
        validateObjectKey(objectKey);
        if (clusterEnabled) {
            try {
                return requireRedis().exists(objectKey);
            } catch (RuntimeException e) {
                throw failClosed(objectKey, e);
            }
        }
        return Files.isRegularFile(resolve(objectKey));
    }

    public void write(String objectKey, byte[] content) {
        validateObjectKey(objectKey);
        if (content == null) {
            throw invalidKey("content must not be null");
        }
        if (clusterEnabled) {
            try {
                requireRedis().setBytes(objectKey, content);
            } catch (RuntimeException e) {
                throw failClosed(objectKey, e);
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
            throw new SimulationException("SIM-500-001",
                    "Shared storage write failed",
                    true,
                    "INTERNAL_ERROR",
                    Map.of("objectKey", objectKey));
        }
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
                throw failClosed(objectKey, e);
            }
        }
        Path target = resolve(objectKey);
        try {
            return Files.deleteIfExists(target);
        } catch (IOException e) {
            throw new SimulationException("SIM-500-001",
                    "Shared storage delete failed",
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

    private SimulationRedisClient requireRedis() {
        if (redis == null || !redis.isEnabled()) {
            throw new IllegalStateException("sim-redis is not configured");
        }
        return redis;
    }

    private byte[] redisGet(String objectKey) {
        try {
            return requireRedis().getBytes(objectKey);
        } catch (RuntimeException e) {
            throw failClosed(objectKey, e);
        }
    }

    private static SimulationException failClosed(String objectKey, RuntimeException cause) {
        return new SimulationException("SIM-503-001",
                "Shared storage unavailable",
                true,
                "INTERNAL_ERROR",
                Map.of("objectKey", String.valueOf(objectKey)));
    }

    private static SimulationException invalidKey(String message) {
        return new SimulationException("SIM-400-003", message, false, "INVALID_MODEL", Map.of());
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

    public record ResultWrite(String objectKey, String sha256, long sizeBytes) {
    }
}
