package com.sconnect.simulation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sconnect.simulation.config.SimulationProperties;
import com.sconnect.simulation.model.SimulationContracts.SimTaskResponseMessage;
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskStatusView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sprint 4 (4.4.5) s4-events: shared state authority for task execution.
 *
 * <p>Holds the terminal task message, the query status view, cancellation markers, and the
 * single-execution claim. In cluster mode ({@code SC_SIM_CLUSTER_ENABLED}) all four live in the
 * shared Redis instance (AOF) so every {@code simulation-service} replica observes the same
 * authority and duplicate Kafka deliveries are idempotent by {@code taskId}. In single-node mode
 * (default) the exact same semantics are kept in process-local maps. Thread handles stay local to
 * the orchestrator and are never used as cross-node authority.</p>
 *
 * <p>Claims are always written with a TTL ({@link #tryClaim(String, String, int)}) so a crashed
 * replica can never leave a permanent lock behind. Redis failures propagate to the caller so the
 * Kafka listener fails closed (no premature ack) instead of silently re-executing a task.</p>
 */
public class SimTaskStateStore implements AutoCloseable {

    public static final String KEY_PREFIX = "sc:sim:task:";
    public static final String TERMINAL_SUFFIX = ":terminal";
    public static final String VIEW_SUFFIX = ":view";
    public static final String CANCEL_SUFFIX = ":cancel";
    public static final String CLAIM_PREFIX = "sc:sim:claim:";

    public static final int TERMINAL_TTL_SECONDS = 24 * 3600;
    public static final int VIEW_TTL_SECONDS = 24 * 3600;
    public static final int CANCEL_TTL_SECONDS = 3600;
    public static final int MIN_CLAIM_TTL_SECONDS = 120;

    /** Compare-and-delete so a replica whose claim expired can never release another owner's claim. */
    static final String CAS_DELETE_SCRIPT =
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end";

    /** Atomic get+delete so a cancellation tombstone is consumed exactly once. */
    static final String CONSUME_SCRIPT =
            "local v = redis.call('get', KEYS[1]); if v then redis.call('del', KEYS[1]) end; return v";

    private static final Logger log = LoggerFactory.getLogger(SimTaskStateStore.class);

    private final ObjectMapper objectMapper;
    private final SimulationRedisClient redis;
    private final boolean shared;
    private final boolean ownsRedis;
    private final ConcurrentHashMap<String, SimTaskResponseMessage> localTerminal = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, SimulationTaskStatusView> localViews = new ConcurrentHashMap<>();
    private final Set<String> localCancelled = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, String> localClaims = new ConcurrentHashMap<>();

    public SimTaskStateStore(ObjectMapper objectMapper, SimulationRedisClient redis) {
        this.objectMapper = objectMapper;
        this.redis = redis;
        this.ownsRedis = redis != null;
        this.shared = redis != null && redis.isEnabled();
    }

    /**
     * Builds the store from {@code SC_SIM_CLUSTER_ENABLED} and the shared Redis environment.
     * Without cluster mode this returns a process-local store (single-node compatibility).
     */
    public static SimTaskStateStore fromEnvironment(ObjectMapper objectMapper, SimulationProperties properties) {
        return fromEnvironment(objectMapper, properties, System.getenv());
    }

    public static SimTaskStateStore fromEnvironment(ObjectMapper objectMapper,
                                                    SimulationProperties properties,
                                                    Map<String, String> env) {
        Map<String, String> environment = env == null ? Map.of() : env;
        String flag = environment.get(SimulationRedisClient.ENV_CLUSTER_ENABLED);
        if (isBlank(flag)) {
            flag = System.getProperty(SimulationRedisClient.ENV_CLUSTER_ENABLED);
        }
        boolean cluster = SimulationRedisClient.isTruthy(flag)
                || (properties != null && properties.isClusterEnabled());
        if (!cluster) {
            return new SimTaskStateStore(objectMapper, null);
        }
        Map<String, String> effective = new HashMap<>();
        String host = environment.get(SimulationRedisClient.ENV_REDIS_HOST);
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
        String port = environment.get(SimulationRedisClient.ENV_REDIS_PORT);
        if (isBlank(port)) {
            port = System.getProperty(SimulationRedisClient.ENV_REDIS_PORT);
        }
        if (isBlank(port) && properties != null && properties.getRedisPort() > 0) {
            port = Integer.toString(properties.getRedisPort());
        }
        if (!isBlank(port)) {
            effective.put(SimulationRedisClient.ENV_REDIS_PORT, port.trim());
        }
        String timeout = environment.get(SimulationRedisClient.ENV_REDIS_TIMEOUT_MS);
        if (isBlank(timeout)) {
            timeout = System.getProperty(SimulationRedisClient.ENV_REDIS_TIMEOUT_MS);
        }
        if (isBlank(timeout) && properties != null && properties.getRedisTimeoutMs() > 0) {
            timeout = Integer.toString(properties.getRedisTimeoutMs());
        }
        if (!isBlank(timeout)) {
            effective.put(SimulationRedisClient.ENV_REDIS_TIMEOUT_MS, timeout.trim());
        }
        String password = environment.get(SimulationRedisClient.ENV_REDIS_PASSWORD);
        if (!isBlank(password)) {
            effective.put(SimulationRedisClient.ENV_REDIS_PASSWORD, password);
        }
        return new SimTaskStateStore(objectMapper, new SimulationRedisClient(effective));
    }

    public boolean isShared() {
        return shared;
    }

    public static String terminalKey(String taskId) {
        return KEY_PREFIX + taskId + TERMINAL_SUFFIX;
    }

    public static String viewKey(String taskId) {
        return KEY_PREFIX + taskId + VIEW_SUFFIX;
    }

    public static String cancelKey(String taskId) {
        return KEY_PREFIX + taskId + CANCEL_SUFFIX;
    }

    public static String claimKey(String taskId) {
        return CLAIM_PREFIX + taskId;
    }

    // --- terminal messages ---

    public SimTaskResponseMessage getTerminal(String taskId) {
        if (taskId == null) {
            return null;
        }
        if (!shared) {
            return localTerminal.get(taskId);
        }
        String json = redis.get(terminalKey(taskId));
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, SimTaskResponseMessage.class);
        } catch (Exception e) {
            log.warn("Unable to decode shared terminal message for task {}: {}", taskId, e.getMessage());
            return null;
        }
    }

    public void putTerminal(SimTaskResponseMessage message) {
        if (message == null || message.taskId() == null) {
            return;
        }
        if (!shared) {
            localTerminal.put(message.taskId(), message);
            return;
        }
        try {
            redis.set(terminalKey(message.taskId()), objectMapper.writeValueAsString(message), TERMINAL_TTL_SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException("Unable to persist terminal task message: " + e.getMessage(), e);
        }
    }

    // --- query status view ---

    public SimulationTaskStatusView getView(String taskId) {
        if (taskId == null) {
            return null;
        }
        if (!shared) {
            return localViews.get(taskId);
        }
        String json = redis.get(viewKey(taskId));
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, SimulationTaskStatusView.class);
        } catch (Exception e) {
            log.warn("Unable to decode shared task view for task {}: {}", taskId, e.getMessage());
            return null;
        }
    }

    public void putView(SimulationTaskStatusView view) {
        if (view == null || view.taskId() == null) {
            return;
        }
        if (!shared) {
            localViews.put(view.taskId(), view);
            return;
        }
        try {
            redis.set(viewKey(view.taskId()), objectMapper.writeValueAsString(view), VIEW_TTL_SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException("Unable to persist task view: " + e.getMessage(), e);
        }
    }

    // --- cancellation markers ---

    public void markCancelled(String taskId) {
        if (taskId == null || taskId.isBlank()) {
            return;
        }
        if (!shared) {
            localCancelled.add(taskId);
            return;
        }
        redis.set(cancelKey(taskId), "1", CANCEL_TTL_SECONDS);
    }

    public boolean isCancelled(String taskId) {
        if (taskId == null) {
            return false;
        }
        if (!shared) {
            return localCancelled.contains(taskId);
        }
        return redis.exists(cancelKey(taskId));
    }

    public boolean consumeCancelled(String taskId) {
        if (taskId == null) {
            return false;
        }
        if (!shared) {
            return localCancelled.remove(taskId);
        }
        Object result = redis.eval(CONSUME_SCRIPT, List.of(cancelKey(taskId)), List.of());
        return truthy(result);
    }

    public void clearCancelled(String taskId) {
        if (taskId == null) {
            return;
        }
        if (!shared) {
            localCancelled.remove(taskId);
            return;
        }
        redis.del(cancelKey(taskId));
    }

    // --- single-execution claim (TTL bounded, never a permanent lock) ---

    public boolean tryClaim(String taskId, String owner, int ttlSeconds) {
        if (taskId == null || owner == null) {
            return false;
        }
        int effectiveTtl = Math.max(1, ttlSeconds);
        if (!shared) {
            return localClaims.putIfAbsent(taskId, owner) == null;
        }
        return redis.setIfAbsent(claimKey(taskId), owner, effectiveTtl);
    }

    public boolean ownsClaim(String taskId, String owner) {
        if (taskId == null || owner == null) {
            return false;
        }
        if (!shared) {
            return owner.equals(localClaims.get(taskId));
        }
        return owner.equals(redis.get(claimKey(taskId)));
    }

    public boolean releaseClaim(String taskId, String owner) {
        if (taskId == null || owner == null) {
            return false;
        }
        if (!shared) {
            return localClaims.remove(taskId, owner);
        }
        Object result = redis.eval(CAS_DELETE_SCRIPT, List.of(claimKey(taskId)), List.of(owner));
        return truthy(result);
    }

    @Override
    public void close() {
        if (ownsRedis && redis != null) {
            redis.close();
        }
    }

    private static boolean truthy(Object result) {
        if (result == null) {
            return false;
        }
        if (result instanceof Number number) {
            return number.longValue() != 0L;
        }
        if (result instanceof byte[] bytes) {
            return truthy(new String(bytes, StandardCharsets.UTF_8));
        }
        String text = result.toString().trim();
        return !text.isEmpty() && !"0".equals(text) && !"null".equalsIgnoreCase(text);
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
