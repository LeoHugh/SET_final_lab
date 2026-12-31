// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.queue.util.ScCoreComponent;
import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.model.CoreSimulationContracts;
import com.sconnect.server.simulation.model.CoreSimulationException;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Sprint 4 (4.4.5) PBI-21 / AC-21-4 / AC-21-3 / AC-21-6: cluster admission control for core task
 * submission. When {@code SC_SIM_CLUSTER_ENABLED=true} both the explicit {@code Idempotency-Key}
 * binding (tenant + user + route + key) and the global in-flight capacity reservation are performed
 * in a single atomic Redis Lua script, so concurrent cores can never double-reserve or create two
 * tasks for the same idempotent request. Any Redis failure fails closed (503 SIM-503-001) and the
 * caller must not write the main DB. Reservations carry a timestamp for the stale-reservation
 * fallback (crashed node / lost terminal event) and are released immediately on terminal state.
 */
@ScCoreComponent
@Service
public class SimulationClusterAdmissionService {

    public static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    public static final String ROUTE_SUBMIT_TASK = "POST /api/simulation/tasks";
    public static final int IDEMPOTENCY_TTL_SECONDS = 24 * 3600;
    public static final int RESERVATION_TTL_SECONDS = 3600;
    public static final int MAX_IDEMPOTENCY_KEY_LENGTH = 255;

    private static final String INFLIGHT_KEY = "sc:sim:capacity:inflight";
    private static final String IDEMPOTENCY_KEY_PREFIX = "sc:sim:idem:";
    private static final Logger log = LoggerFactory.getLogger(SimulationClusterAdmissionService.class);

    /** Outcome of an atomic admission attempt. */
    public enum Outcome { RESERVED, HIT, CONFLICT, FULL }

    public record AdmissionDecision(Outcome outcome, UUID taskId, long inFlight, long capacity) {
        public boolean isReserved() {
            return outcome == Outcome.RESERVED;
        }

        public boolean isHit() {
            return outcome == Outcome.HIT;
        }

        public boolean isConflict() {
            return outcome == Outcome.CONFLICT;
        }

        public boolean isFull() {
            return outcome == Outcome.FULL;
        }
    }

    /**
     * Single atomic script: idempotency lookup + stale reservation sweep + capacity check + reserve.
     * ARGV: 1=taskId 2=payloadHash 3=capacity 4=nowMs 5=staleMs 6=idemTtlSec 7=reserveTtlSec 8=hasIdem
     */
    static final String ADMIT_SCRIPT = """
            local taskId = ARGV[1]
            local payloadHash = ARGV[2]
            local capacity = tonumber(ARGV[3])
            local now = tonumber(ARGV[4])
            local stale = tonumber(ARGV[5])
            local idemTtl = tonumber(ARGV[6])
            local reserveTtl = tonumber(ARGV[7])
            local hasIdem = ARGV[8]
            if hasIdem == '1' then
              local existing = redis.call('HMGET', KEYS[2], 'payloadHash', 'taskId')
              if existing[2] then
                if existing[1] == payloadHash then
                  return {'HIT', existing[2], '0', tostring(capacity)}
                end
                return {'CONFLICT', '', '0', tostring(capacity)}
              end
            end
            local all = redis.call('HGETALL', KEYS[1])
            local count = 0
            for i = 1, #all, 2 do
              local ts = tonumber(all[i + 1]) or 0
              if now - ts > stale then
                redis.call('HDEL', KEYS[1], all[i])
              else
                count = count + 1
              end
            end
            if count >= capacity then
              return {'FULL', '', tostring(count), tostring(capacity)}
            end
            redis.call('HSET', KEYS[1], taskId, tostring(now))
            redis.call('PEXPIRE', KEYS[1], reserveTtl * 1000)
            if hasIdem == '1' then
              redis.call('HSET', KEYS[2], 'payloadHash', payloadHash, 'taskId', taskId)
              redis.call('EXPIRE', KEYS[2], idemTtl)
            end
            return {'RESERVED', taskId, tostring(count + 1), tostring(capacity)}
            """;

    static final String RELEASE_SCRIPT = """
            local removed = redis.call('HDEL', KEYS[1], ARGV[1])
            if redis.call('HLEN', KEYS[1]) == 0 then
              redis.call('DEL', KEYS[1])
            end
            return removed
            """;

    static final String ROLLBACK_IDEM_SCRIPT = """
            local owner = redis.call('HGET', KEYS[1], 'taskId')
            if owner and owner == ARGV[1] then
              redis.call('DEL', KEYS[1])
              return 1
            end
            return 0
            """;

    private final CoreSimulationProperties properties;
    private final SimulationInternalClient internalClient;
    private final SimulationSharedRedisClient redis;
    private final boolean active;

    @Autowired
    public SimulationClusterAdmissionService(CoreSimulationProperties properties,
                                             SimulationInternalClient internalClient) {
        this(properties, internalClient, new SimulationSharedRedisClient(envFrom(properties)));
    }

    public SimulationClusterAdmissionService(CoreSimulationProperties properties,
                                             SimulationInternalClient internalClient,
                                             SimulationSharedRedisClient redis) {
        this.properties = properties;
        this.internalClient = internalClient;
        this.redis = redis;
        this.active = properties != null
                && (properties.isClusterEnabled() || SimulationSharedRedisClient.isClusterEnabled(System.getenv()));
    }

    public boolean isActive() {
        return active;
    }

    public CoreSimulationException failClosed(String reason, RuntimeException cause) {
        log.warn("Simulation cluster admission fail-closed: {}", reason);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("reason", reason);
        if (cause != null) {
            details.put("error", cause.getClass().getSimpleName());
        }
        return new CoreSimulationException(CoreSimulationContracts.SimulationErrorCode.SERVICE_UNAVAILABLE,
                "Simulation shared state is unavailable, please retry later", details);
    }

    /**
     * Atomic idempotency + capacity admission. Never mutates DB. Throws fail-closed 503 when the
     * shared Redis is disabled/unreachable.
     */
    public AdmissionDecision admit(UUID tenantId,
                                   UUID userId,
                                   String route,
                                   String idempotencyKey,
                                   String payloadHash,
                                   UUID proposedTaskId) {
        String safeRoute = route == null || route.isBlank() ? ROUTE_SUBMIT_TASK : route;
        String idemKey = normalizeKey(idempotencyKey);
        String keyHash = idemKey == null ? null : sha256Hex(idemKey);
        boolean hasIdem = keyHash != null;
        int healthy = internalClient == null ? 0 : Math.max(0, internalClient.healthyReplicaCount());
        long capacity = (long) healthy * (properties.getMaxConcurrent() + properties.getQueueCapacity());
        String inflightKey = INFLIGHT_KEY;
        String idemRedisKey = hasIdem
                ? IDEMPOTENCY_KEY_PREFIX + tenantToken(tenantId) + ":" + tenantToken(userId) + ":"
                    + routeToken(safeRoute) + ":" + keyHash
                : inflightKey + ":none";
        long now = System.currentTimeMillis();
        long staleMs = Math.max(properties.getTaskTimeoutSeconds() * 1000L + 30000L, 60000L);
        if (redis == null || !redis.isEnabled()) {
            throw failClosed("redis-disabled", null);
        }
        Object raw;
        try {
            raw = redis.eval(ADMIT_SCRIPT,
                    List.of(inflightKey, idemRedisKey),
                    List.of(proposedTaskId.toString(),
                            payloadHash == null ? "" : payloadHash,
                            Long.toString(capacity),
                            Long.toString(now),
                            Long.toString(staleMs),
                            Integer.toString(IDEMPOTENCY_TTL_SECONDS),
                            Integer.toString(RESERVATION_TTL_SECONDS),
                            hasIdem ? "1" : "0"));
        } catch (RuntimeException e) {
            throw failClosed("redis-unavailable", e);
        }
        List<String> parts = toStringList(raw);
        if (parts.size() < 2) {
            throw failClosed("redis-empty-reply", null);
        }
        return switch (parts.get(0)) {
            case "HIT" -> new AdmissionDecision(Outcome.HIT, parseUuid(parts.get(1)), 0L, capacity);
            case "CONFLICT" -> new AdmissionDecision(Outcome.CONFLICT, null, 0L, capacity);
            case "FULL" -> new AdmissionDecision(Outcome.FULL, null,
                    parts.size() > 2 ? parseLong(parts.get(2)) : capacity, capacity);
            case "RESERVED" -> new AdmissionDecision(Outcome.RESERVED, parseUuid(parts.get(1)),
                    parts.size() > 2 ? parseLong(parts.get(2)) : 1L, capacity);
            default -> throw failClosed("redis-unexpected-reply", null);
        };
    }

    /** Releases an in-flight reservation (terminal state, failed persist, conflict rollback). */
    public void release(UUID taskId) {
        if (taskId == null || redis == null || !redis.isEnabled()) {
            return;
        }
        try {
            redis.eval(RELEASE_SCRIPT, List.of(INFLIGHT_KEY), List.of(taskId.toString()));
        } catch (RuntimeException e) {
            log.warn("Unable to release simulation reservation for {}: {}", taskId, e.getMessage());
        }
    }

    /** Removes the idempotency binding only when it still points at the failed task. */
    public void rollbackIdempotency(UUID tenantId, UUID userId, String route, String idempotencyKey, UUID taskId) {
        String key = normalizeKey(idempotencyKey);
        if (key == null || taskId == null || redis == null || !redis.isEnabled()) {
            return;
        }
        String safeRoute = route == null || route.isBlank() ? ROUTE_SUBMIT_TASK : route;
        String idemRedisKey = IDEMPOTENCY_KEY_PREFIX + tenantToken(tenantId) + ":" + tenantToken(userId) + ":"
                + routeToken(safeRoute) + ":" + sha256Hex(key);
        try {
            redis.eval(ROLLBACK_IDEM_SCRIPT, List.of(idemRedisKey), List.of(taskId.toString()));
        } catch (RuntimeException e) {
            log.warn("Unable to roll back simulation idempotency key for {}: {}", taskId, e.getMessage());
        }
    }

    public long currentInFlight() {
        if (redis == null || !redis.isEnabled()) {
            return 0L;
        }
        try {
            Object raw = redis.eval("return redis.call('HLEN', KEYS[1])", List.of(INFLIGHT_KEY), List.of());
            return parseLong(String.valueOf(raw));
        } catch (RuntimeException e) {
            log.warn("Unable to read simulation in-flight counter: {}", e.getMessage());
            return 0L;
        }
    }

    @PreDestroy
    public void close() {
        if (redis != null) {
            redis.close();
        }
    }

    public static String normalizeKey(String idempotencyKey) {
        if (idempotencyKey == null) {
            return null;
        }
        String trimmed = idempotencyKey.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            return trimmed.substring(0, MAX_IDEMPOTENCY_KEY_LENGTH);
        }
        return trimmed;
    }

    public static String pipelineHash(String canonicalPayloadText) {
        return sha256Hex(canonicalPayloadText == null ? "null" : canonicalPayloadText);
    }

    public static String sha256Hex(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String routeToken(String route) {
        return route.replace('/', '_').replace(' ', '_').replace(':', '_');
    }

    private static String tenantToken(UUID id) {
        return id == null ? "null" : id.toString();
    }

    private static Map<String, String> envFrom(CoreSimulationProperties properties) {
        Map<String, String> env = new LinkedHashMap<>();
        if (properties != null) {
            if (properties.getRedisHost() != null) {
                env.put(SimulationSharedRedisClient.ENV_REDIS_HOST, properties.getRedisHost());
            }
            env.put(SimulationSharedRedisClient.ENV_REDIS_PORT, Integer.toString(properties.getRedisPort()));
            env.put(SimulationSharedRedisClient.ENV_REDIS_TIMEOUT_MS, Integer.toString(properties.getRedisTimeoutMs()));
        }
        return env;
    }

    private static List<String> toStringList(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        java.util.ArrayList<String> out = new java.util.ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof byte[] bytes) {
                out.add(new String(bytes, StandardCharsets.UTF_8));
            } else {
                out.add(item == null ? "" : String.valueOf(item));
            }
        }
        return out;
    }

    private static UUID parseUuid(String raw) {
        try {
            return UUID.fromString(raw.trim());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static long parseLong(String raw) {
        try {
            return Long.parseLong(raw.trim());
        } catch (RuntimeException e) {
            return 0L;
        }
    }

}
