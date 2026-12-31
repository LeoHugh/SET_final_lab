package com.sconnect.server.simulation.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import redis.clients.jedis.ClientSetInfoConfig;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;
import redis.clients.jedis.params.SetParams;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Sprint 4 (4.4.5) shared Redis client for the simulation service.
 *
 * <p>Built on the Spring Boot managed Jedis 6.x client (single reused {@link JedisPool}, bounded
 * connect/socket timeouts, closed on shutdown). Keys are UTF-8 encoded strings and values are raw
 * binary bytes so core ({@code CoreSharedStorageService}) and simulation-service
 * ({@code SharedStorageService}) share exactly the same Redis key names and byte encoding.</p>
 *
 * <p>Also exposes generic atomic primitives ({@code setIfAbsent}, {@code incr}, {@code eval}) used by
 * later Sprint 4 slices (global rate limit / explicit idempotency) without introducing a second
 * Redis client implementation.</p>
 */
public class SimulationSharedRedisClient implements AutoCloseable {

    public static final String ENV_CLUSTER_ENABLED = "SC_SIM_CLUSTER_ENABLED";
    public static final String ENV_REDIS_HOST = "SC_SIM_REDIS_HOST";
    public static final String ENV_REDIS_PORT = "SC_SIM_REDIS_PORT";
    public static final String ENV_REDIS_PASSWORD = "SC_SIM_REDIS_PASSWORD";
    public static final String ENV_REDIS_TIMEOUT_MS = "SC_SIM_REDIS_TIMEOUT_MS";
    public static final String DEFAULT_REDIS_HOST = "sim-redis";
    public static final int DEFAULT_REDIS_PORT = 6379;
    public static final int DEFAULT_TIMEOUT_MS = 400;

    private static final Logger log = LoggerFactory.getLogger(SimulationSharedRedisClient.class);

    private final String host;
    private final int port;
    private final String password;
    private final int timeoutMs;
    private volatile JedisPool pool;
    private volatile boolean closed;

    public SimulationSharedRedisClient() {
        this(System.getenv());
    }

    public SimulationSharedRedisClient(Map<String, String> env) {
        String h = env == null ? null : env.get(ENV_REDIS_HOST);
        this.host = h == null ? "" : h.trim();
        this.port = parsePort(env == null ? null : env.get(ENV_REDIS_PORT));
        String pw = env == null ? null : env.get(ENV_REDIS_PASSWORD);
        this.password = pw == null ? "" : pw;
        this.timeoutMs = parseTimeout(env == null ? null : env.get(ENV_REDIS_TIMEOUT_MS));
    }

    public static boolean isClusterEnabled(Map<String, String> env) {
        String raw = env == null ? null : env.get(ENV_CLUSTER_ENABLED);
        if (isBlank(raw)) {
            raw = System.getenv(ENV_CLUSTER_ENABLED);
        }
        if (isBlank(raw)) {
            raw = System.getProperty(ENV_CLUSTER_ENABLED);
        }
        return isTruthy(raw);
    }

    public static boolean isTruthy(String value) {
        if (value == null) {
            return false;
        }
        String v = value.trim().toLowerCase(Locale.ROOT);
        return "true".equals(v) || "1".equals(v) || "yes".equals(v) || "on".equals(v);
    }

    public boolean isEnabled() {
        return !closed && !host.isEmpty();
    }

    public String host() {
        return host;
    }

    public int port() {
        return port;
    }

    public int timeoutMs() {
        return timeoutMs;
    }

    public String get(String key) {
        if (!isEnabled() || key == null) {
            return null;
        }
        return execute(jedis -> jedis.get(key));
    }

    public void set(String key, String value, int ttlSeconds) {
        if (!isEnabled() || key == null || value == null) {
            return;
        }
        execute(jedis -> {
            if (ttlSeconds > 0) {
                return jedis.set(key, value, SetParams.setParams().ex(ttlSeconds));
            }
            return jedis.set(key, value);
        });
    }

    public void del(String key) {
        if (!isEnabled() || key == null) {
            return;
        }
        execute(jedis -> jedis.del(key));
    }

    public boolean delete(String key) {
        if (!isEnabled() || key == null) {
            return false;
        }
        Long removed = execute(jedis -> jedis.del(key));
        return removed != null && removed > 0;
    }

    public boolean exists(String key) {
        if (!isEnabled() || key == null) {
            return false;
        }
        Boolean exists = execute(jedis -> jedis.exists(key));
        return Boolean.TRUE.equals(exists);
    }

    public byte[] getBytes(String key) {
        if (!isEnabled() || key == null) {
            return null;
        }
        return execute(jedis -> jedis.get(key.getBytes(StandardCharsets.UTF_8)));
    }

    public void setBytes(String key, byte[] value) {
        setBytes(key, value, 0);
    }

    public void setBytes(String key, byte[] value, int ttlSeconds) {
        if (!isEnabled() || key == null || value == null) {
            return;
        }
        byte[] rawKey = key.getBytes(StandardCharsets.UTF_8);
        execute(jedis -> {
            if (ttlSeconds > 0) {
                return jedis.set(rawKey, value, SetParams.setParams().ex(ttlSeconds));
            }
            return jedis.set(rawKey, value);
        });
    }

    public boolean setIfAbsent(String key, String value, int ttlSeconds) {
        if (!isEnabled() || key == null || value == null) {
            return false;
        }
        String result = execute(jedis -> {
            SetParams params = SetParams.setParams().nx();
            if (ttlSeconds > 0) {
                params.ex(ttlSeconds);
            }
            return jedis.set(key, value, params);
        });
        return "OK".equals(result);
    }

    public long incr(String key) {
        if (!isEnabled() || key == null) {
            return 0L;
        }
        Long value = execute(jedis -> jedis.incr(key));
        return value == null ? 0L : value;
    }

    public boolean expire(String key, int ttlSeconds) {
        if (!isEnabled() || key == null || ttlSeconds <= 0) {
            return false;
        }
        Long result = execute(jedis -> jedis.expire(key, ttlSeconds));
        return result != null && result > 0;
    }

    /**
     * Generic atomic script entry point for later Sprint 4 slices (rate limit / idempotency).
     */
    public Object eval(String script, List<String> keys, List<String> args) {
        if (!isEnabled() || script == null) {
            return null;
        }
        List<String> safeKeys = keys == null ? List.of() : keys;
        List<String> safeArgs = args == null ? List.of() : args;
        return execute(jedis -> jedis.eval(script, safeKeys, safeArgs));
    }

    public Object evalBytes(byte[] script, List<byte[]> keys, List<byte[]> args) {
        if (!isEnabled() || script == null) {
            return null;
        }
        List<byte[]> safeKeys = keys == null ? List.of() : keys;
        List<byte[]> safeArgs = args == null ? List.of() : args;
        return execute(jedis -> jedis.eval(script, safeKeys, safeArgs));
    }

    /**
     * s4-events: publishes one cross-node broadcast message on a Redis pub/sub channel. Errors
     * propagate to the caller (best-effort callers swallow them).
     */
    public long publish(String channel, String message) {
        if (!isEnabled() || channel == null || message == null) {
            return 0L;
        }
        Long subscribers = execute(jedis -> jedis.publish(channel, message));
        return subscribers == null ? 0L : subscribers;
    }

    /**
     * s4-events: opens one dedicated blocking subscriber connection on the same shared Redis
     * host/port/password. Socket timeout is infinite because SUBSCRIBE blocks; the caller owns and
     * closes the returned {@link Jedis} connection.
     */
    public Jedis newSubscriberConnection() {
        if (!isEnabled()) {
            throw new IllegalStateException("sim-redis is not configured");
        }
        DefaultJedisClientConfig.Builder builder = DefaultJedisClientConfig.builder()
                .connectionTimeoutMillis(timeoutMs)
                .socketTimeoutMillis(0)
                .blockingSocketTimeoutMillis(0)
                .clientSetInfoConfig(ClientSetInfoConfig.DISABLED);
        if (!password.isEmpty()) {
            builder.password(password);
        }
        Jedis jedis = new Jedis(new HostAndPort(host, port), builder.build());
        jedis.connect();
        return jedis;
    }

    private <T> T execute(Function<Jedis, T> operation) {
        try (Jedis jedis = pool().getResource()) {
            return operation.apply(jedis);
        } catch (RuntimeException e) {
            throw new IllegalStateException("sim-redis unavailable: " + e.getMessage(), e);
        }
    }

    private JedisPool pool() {
        JedisPool current = pool;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (closed) {
                throw new IllegalStateException("sim-redis client is closed");
            }
            if (pool == null) {
                JedisPoolConfig config = new JedisPoolConfig();
                config.setMaxTotal(16);
                config.setMaxIdle(8);
                config.setMinIdle(0);
                config.setMaxWait(Duration.ofMillis(timeoutMs));
                config.setBlockWhenExhausted(true);
                config.setTestOnBorrow(true);
                config.setJmxEnabled(false);
                DefaultJedisClientConfig.Builder builder = DefaultJedisClientConfig.builder()
                        .connectionTimeoutMillis(timeoutMs)
                        .socketTimeoutMillis(timeoutMs)
                        .blockingSocketTimeoutMillis(timeoutMs)
                        .clientSetInfoConfig(ClientSetInfoConfig.DISABLED);
                if (!password.isEmpty()) {
                    builder.password(password);
                }
                pool = new JedisPool(config, new HostAndPort(host, port), builder.build());
            }
            return pool;
        }
    }

    @Override
    public void close() {
        JedisPool current;
        synchronized (this) {
            closed = true;
            current = pool;
            pool = null;
        }
        if (current != null) {
            try {
                current.close();
            } catch (RuntimeException e) {
                log.debug("Error closing sim-redis pool: {}", e.getMessage());
            }
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static int parsePort(String rawPort) {
        if (rawPort != null && !rawPort.isBlank()) {
            try {
                int parsed = Integer.parseInt(rawPort.trim());
                if (parsed > 0 && parsed <= 65535) {
                    return parsed;
                }
            } catch (NumberFormatException ignored) {
                log.warn("Ignoring invalid {} value; using {}", ENV_REDIS_PORT, DEFAULT_REDIS_PORT);
            }
        }
        return DEFAULT_REDIS_PORT;
    }

    private static int parseTimeout(String rawTimeout) {
        if (rawTimeout != null && !rawTimeout.isBlank()) {
            try {
                int parsed = Integer.parseInt(rawTimeout.trim());
                if (parsed >= 50 && parsed <= 5000) {
                    return parsed;
                }
            } catch (NumberFormatException ignored) {
                log.warn("Ignoring invalid {} value; using {}", ENV_REDIS_TIMEOUT_MS, DEFAULT_TIMEOUT_MS);
            }
        }
        return DEFAULT_TIMEOUT_MS;
    }
}
