// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import org.junit.jupiter.api.Test;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.params.SetParams;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Sprint 4 (4.4.5) unit tests for {@link SimulationSharedRedisClient}: configuration parsing,
 * disabled short-circuits, JedisPool command execution (get/set/del/exists/bytes/atomic/pubsub),
 * exception wrapping, resource closing and shutdown.
 */
class SimulationSharedRedisClientTest {

    private static final String HOST = "127.0.0.1";

    private static SimulationSharedRedisClient clientWithMockPool(JedisPool pool, Jedis jedis) throws Exception {
        SimulationSharedRedisClient client = new SimulationSharedRedisClient(
                Map.of(SimulationSharedRedisClient.ENV_REDIS_HOST, HOST,
                        SimulationSharedRedisClient.ENV_REDIS_PORT, "6379"));
        Field field = SimulationSharedRedisClient.class.getDeclaredField("pool");
        field.setAccessible(true);
        field.set(client, pool);
        when(pool.getResource()).thenReturn(jedis);
        return client;
    }

    @Test
    void parsesConfigurationWithDefaultsAndBoundaries() {
        SimulationSharedRedisClient empty = new SimulationSharedRedisClient(Map.of());
        assertThat(empty.host()).isEmpty();
        assertThat(empty.port()).isEqualTo(SimulationSharedRedisClient.DEFAULT_REDIS_PORT);
        assertThat(empty.timeoutMs()).isEqualTo(SimulationSharedRedisClient.DEFAULT_TIMEOUT_MS);
        assertThat(empty.isEnabled()).isFalse();

        SimulationSharedRedisClient nullEnv = new SimulationSharedRedisClient(null);
        assertThat(nullEnv.host()).isEmpty();
        assertThat(nullEnv.isEnabled()).isFalse();

        SimulationSharedRedisClient configured = new SimulationSharedRedisClient(
                Map.of("SC_SIM_REDIS_HOST", "  redis-a  ", "SC_SIM_REDIS_PORT", " 6380 ",
                        "SC_SIM_REDIS_TIMEOUT_MS", " 1200 "));
        assertThat(configured.host()).isEqualTo("redis-a");
        assertThat(configured.port()).isEqualTo(6380);
        assertThat(configured.timeoutMs()).isEqualTo(1200);
        assertThat(configured.isEnabled()).isTrue();

        SimulationSharedRedisClient minTimeout = new SimulationSharedRedisClient(
                Map.of("SC_SIM_REDIS_HOST", HOST, "SC_SIM_REDIS_TIMEOUT_MS", "50"));
        assertThat(minTimeout.timeoutMs()).isEqualTo(50);

        SimulationSharedRedisClient maxTimeout = new SimulationSharedRedisClient(
                Map.of("SC_SIM_REDIS_HOST", HOST, "SC_SIM_REDIS_TIMEOUT_MS", "5000"));
        assertThat(maxTimeout.timeoutMs()).isEqualTo(5000);

        // out-of-range / non-numeric values fall back to defaults
        for (String badPort : new String[]{"0", "65536", "-1", "abc"}) {
            SimulationSharedRedisClient c = new SimulationSharedRedisClient(
                    Map.of("SC_SIM_REDIS_HOST", HOST, "SC_SIM_REDIS_PORT", badPort));
            assertThat(c.port()).as("bad port %s", badPort)
                    .isEqualTo(SimulationSharedRedisClient.DEFAULT_REDIS_PORT);
        }
        for (String badTimeout : new String[]{"49", "5001", "abc"}) {
            SimulationSharedRedisClient c = new SimulationSharedRedisClient(
                    Map.of("SC_SIM_REDIS_HOST", HOST, "SC_SIM_REDIS_TIMEOUT_MS", badTimeout));
            assertThat(c.timeoutMs()).as("bad timeout %s", badTimeout)
                    .isEqualTo(SimulationSharedRedisClient.DEFAULT_TIMEOUT_MS);
        }
        SimulationSharedRedisClient blankHost = new SimulationSharedRedisClient(
                Map.of("SC_SIM_REDIS_HOST", "   "));
        assertThat(blankHost.isEnabled()).isFalse();
    }

    @Test
    void truthyAndClusterFlagParsing() {
        for (String truthy : new String[]{"true", "TRUE", " 1 ", "yes", "ON"}) {
            assertThat(SimulationSharedRedisClient.isTruthy(truthy)).as("truthy %s", truthy).isTrue();
        }
        for (String falsy : new String[]{null, "", "false", "0", "no", "off", "enabled"}) {
            assertThat(SimulationSharedRedisClient.isTruthy(falsy)).as("falsy %s", falsy).isFalse();
        }
        assertThat(SimulationSharedRedisClient.isClusterEnabled(
                Map.of(SimulationSharedRedisClient.ENV_CLUSTER_ENABLED, "true"))).isTrue();
        assertThat(SimulationSharedRedisClient.isClusterEnabled(Map.of())).isFalse();
        assertThat(SimulationSharedRedisClient.isClusterEnabled(null)).isFalse();
    }

    @Test
    void disabledClientShortCircuitsAllOperationsWithoutTouchingRedis() {
        SimulationSharedRedisClient disabled = new SimulationSharedRedisClient(Map.of());
        assertThat(disabled.isEnabled()).isFalse();
        assertThat(disabled.get("k")).isNull();
        disabled.set("k", "v", 30);
        disabled.set("k", "v", 0);
        disabled.del("k");
        assertThat(disabled.delete("k")).isFalse();
        assertThat(disabled.exists("k")).isFalse();
        assertThat(disabled.getBytes("k")).isNull();
        disabled.setBytes("k", new byte[]{1});
        disabled.setBytes("k", new byte[]{1}, 30);
        assertThat(disabled.setIfAbsent("k", "v", 30)).isFalse();
        assertThat(disabled.incr("k")).isZero();
        assertThat(disabled.expire("k", 30)).isFalse();
        assertThat(disabled.eval("return 1", List.of("k"), List.of("a"))).isNull();
        assertThat(disabled.evalBytes("return 1".getBytes(StandardCharsets.UTF_8),
                List.of("k".getBytes(StandardCharsets.UTF_8)), List.of("a".getBytes(StandardCharsets.UTF_8)))).isNull();
        assertThat(disabled.publish("ch", "msg")).isZero();
        assertThatThrownBy(disabled::newSubscriberConnection)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not configured");
        disabled.close();
    }

    @Test
    void stringAndByteCommandsExecuteOnPooledJedisAndCloseIt() throws Exception {
        JedisPool pool = mock(JedisPool.class);
        Jedis jedis = mock(Jedis.class);
        SimulationSharedRedisClient client = clientWithMockPool(pool, jedis);

        when(jedis.get("k")).thenReturn("v");
        assertThat(client.get("k")).isEqualTo("v");
        // null key is ignored before touching the connection
        assertThat(client.get(null)).isNull();

        when(jedis.set(anyString(), anyString())).thenReturn("OK");
        when(jedis.set(anyString(), anyString(), any(SetParams.class))).thenReturn("OK");
        client.set("k", "v", 0);
        client.set("k", "v", 30);
        client.set(null, "v", 30);
        client.set("k", null, 30);
        verify(jedis).set("k", "v");
        verify(jedis).set(org.mockito.ArgumentMatchers.eq("k"), org.mockito.ArgumentMatchers.eq("v"),
                any(SetParams.class));
        verify(jedis, org.mockito.Mockito.times(3)).close();

        when(jedis.del("k")).thenReturn(1L);
        assertThat(client.delete("k")).isTrue();
        client.del("k");
        when(jedis.del("missing")).thenReturn(0L);
        assertThat(client.delete("missing")).isFalse();
        when(jedis.del("null-count")).thenReturn(0L);
        assertThat(client.delete("null-count")).isFalse();

        when(jedis.exists("k")).thenReturn(Boolean.TRUE);
        when(jedis.exists("missing")).thenReturn(Boolean.FALSE);
        when(jedis.exists("null")).thenReturn(false);
        assertThat(client.exists("k")).isTrue();
        assertThat(client.exists("missing")).isFalse();
        assertThat(client.exists("null")).isFalse();
        assertThat(client.exists(null)).isFalse();

        byte[] keyBytes = "bk".getBytes(StandardCharsets.UTF_8);
        byte[] payload = new byte[]{1, 2, 3};
        when(jedis.get(keyBytes)).thenReturn(payload);
        assertThat(client.getBytes("bk")).isEqualTo(payload);
        assertThat(client.getBytes(null)).isNull();

        when(jedis.set(any(byte[].class), any(byte[].class))).thenReturn("OK");
        when(jedis.set(any(byte[].class), any(byte[].class), any(SetParams.class))).thenReturn("OK");
        client.setBytes("bk", payload);
        client.setBytes("bk", payload, 60);
        client.setBytes(null, payload);
        client.setBytes("bk", null);
        verify(jedis).set(keyBytes, payload);
        verify(jedis).set(org.mockito.ArgumentMatchers.eq(keyBytes),
                org.mockito.ArgumentMatchers.eq(payload), any(SetParams.class));

        client.close();
        verify(pool).close();
    }

    @Test
    void atomicPrimitivesAndPubSubExecuteOnPooledJedis() throws Exception {
        JedisPool pool = mock(JedisPool.class);
        Jedis jedis = mock(Jedis.class);
        SimulationSharedRedisClient client = clientWithMockPool(pool, jedis);

        when(jedis.set(anyString(), anyString(), any(SetParams.class))).thenReturn("OK", (String) null);
        assertThat(client.setIfAbsent("lock", "owner", 30)).isTrue();
        assertThat(client.setIfAbsent("lock", "owner", 0)).isFalse();
        assertThat(client.setIfAbsent(null, "owner", 30)).isFalse();
        assertThat(client.setIfAbsent("lock", null, 30)).isFalse();

        when(jedis.incr("counter")).thenReturn(7L);
        when(jedis.incr("null-counter")).thenReturn(0L);
        assertThat(client.incr("counter")).isEqualTo(7L);
        assertThat(client.incr("null-counter")).isZero();
        assertThat(client.incr(null)).isZero();

        when(jedis.expire("k", 30L)).thenReturn(1L);
        when(jedis.expire("missing", 30L)).thenReturn(0L);
        when(jedis.expire("null", 30L)).thenReturn(0L);
        assertThat(client.expire("k", 30)).isTrue();
        assertThat(client.expire("missing", 30)).isFalse();
        assertThat(client.expire("null", 30)).isFalse();
        assertThat(client.expire("k", 0)).isFalse();
        assertThat(client.expire(null, 10)).isFalse();

        List<String> keys = List.of("k1");
        List<String> args = List.of("a1");
        when(jedis.eval("return 1", keys, args)).thenReturn("1");
        assertThat(client.eval("return 1", keys, args)).isEqualTo("1");
        when(jedis.eval("return 2", List.of(), List.of())).thenReturn(2L);
        assertThat(client.eval("return 2", null, null)).isEqualTo(2L);
        assertThat(client.eval(null, keys, args)).isNull();

        List<byte[]> byteKeys = List.of("bk".getBytes(StandardCharsets.UTF_8));
        List<byte[]> byteArgs = List.of("ba".getBytes(StandardCharsets.UTF_8));
        byte[] script = "return 3".getBytes(StandardCharsets.UTF_8);
        when(jedis.eval(script, byteKeys, byteArgs)).thenReturn(3L);
        assertThat(client.evalBytes(script, byteKeys, byteArgs)).isEqualTo(3L);
        when(jedis.eval(script, List.of(), List.of())).thenReturn(4L);
        assertThat(client.evalBytes(script, null, null)).isEqualTo(4L);
        assertThat(client.evalBytes(null, byteKeys, byteArgs)).isNull();

        when(jedis.publish("sim.events", "hello")).thenReturn(5L);
        when(jedis.publish("empty", "hello")).thenReturn(0L);
        assertThat(client.publish("sim.events", "hello")).isEqualTo(5L);
        assertThat(client.publish("empty", "hello")).isZero();
        assertThat(client.publish(null, "hello")).isZero();
        assertThat(client.publish("ch", null)).isZero();

        // null keys are ignored before touching the connection
        verify(jedis, never()).incr((String) null);
    }

    @Test
    void commandFailureWrapsExceptionAndStillClosesJedis() throws Exception {
        JedisPool pool = mock(JedisPool.class);
        Jedis jedis = mock(Jedis.class);
        SimulationSharedRedisClient client = clientWithMockPool(pool, jedis);
        when(jedis.get("k")).thenThrow(new RuntimeException("boom"));

        assertThatThrownBy(() -> client.get("k"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("sim-redis unavailable")
                .hasMessageContaining("boom");
        verify(jedis).close();
    }

    @Test
    void poolExhaustionFailureIsWrappedAsUnavailable() throws Exception {
        JedisPool pool = mock(JedisPool.class);
        Jedis jedis = mock(Jedis.class);
        SimulationSharedRedisClient client = clientWithMockPool(pool, jedis);
        when(pool.getResource()).thenThrow(new RuntimeException("pool exhausted"));

        assertThatThrownBy(() -> client.exists("k"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("sim-redis unavailable");
        verifyNoInteractions(jedis);
    }

    @Test
    void realPoolCreationPathConnectsWithTimeoutAndFailsClosedWhenUnreachable() {
        SimulationSharedRedisClient client = new SimulationSharedRedisClient(
                Map.of("SC_SIM_REDIS_HOST", "127.0.0.1", "SC_SIM_REDIS_PORT", "1",
                        "SC_SIM_REDIS_PASSWORD", "secret", "SC_SIM_REDIS_TIMEOUT_MS", "100"));
        assertThat(client.isEnabled()).isTrue();

        assertThatThrownBy(() -> client.get("k"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("sim-redis unavailable");
        assertThatThrownBy(client::newSubscriberConnection)
                .isInstanceOf(RuntimeException.class);

        client.close();
        assertThat(client.isEnabled()).isFalse();
        assertThat(client.get("k")).isNull();
        // closing twice is idempotent
        client.close();
    }

    @Test
    void operationsAfterCloseAreNoOps() throws Exception {
        JedisPool pool = mock(JedisPool.class);
        Jedis jedis = mock(Jedis.class);
        SimulationSharedRedisClient client = clientWithMockPool(pool, jedis);
        client.close();
        assertThat(client.isEnabled()).isFalse();

        assertThat(client.get("k")).isNull();
        assertThat(client.delete("k")).isFalse();
        assertThat(client.exists("k")).isFalse();
        assertThat(client.incr("k")).isZero();
        assertThat(client.publish("ch", "m")).isZero();
        verify(jedis, never()).get(anyString());
        verifyNoInteractions(jedis);
    }
}
