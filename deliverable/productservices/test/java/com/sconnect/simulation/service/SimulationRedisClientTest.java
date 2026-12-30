package com.sconnect.simulation.service;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 1:1 unit tests for {@link SimulationRedisClient} (Sprint 4 shared Redis entry point).
 */
class SimulationRedisClientTest {

    private Map<String, String> env(int port) {
        return Map.of(
                SimulationRedisClient.ENV_REDIS_HOST, "127.0.0.1",
                SimulationRedisClient.ENV_REDIS_PORT, Integer.toString(port),
                SimulationRedisClient.ENV_REDIS_TIMEOUT_MS, "200");
    }

    @Test
    void binaryGetSetDelRoundTripsRawBytesAcrossReusedPool() throws Exception {
        try (FakeRedisServer server = new FakeRedisServer();
             SimulationRedisClient client = new SimulationRedisClient(env(server.port()))) {
            byte[] payload = new byte[]{0x00, 0x01, (byte) 0xFF, '\r', '\n', '$', '*'};
            String key = "simulation/models/t1/m1/model.xiidm";

            client.setBytes(key, payload);

            assertThat(client.getBytes(key)).isEqualTo(payload);
            assertThat(client.exists(key)).isTrue();
            assertThat(server.raw(key)).isEqualTo(payload);
            assertThat(client.delete(key)).isTrue();
            assertThat(client.delete(key)).isFalse();
            assertThat(client.getBytes(key)).isNull();
            assertThat(client.exists(key)).isFalse();
        }
    }

    @Test
    void stringAndAtomicPrimitivesShareSingleClient() throws Exception {
        try (FakeRedisServer server = new FakeRedisServer();
             SimulationRedisClient client = new SimulationRedisClient(env(server.port()))) {
            client.set("k", "v", 60);
            assertThat(client.get("k")).isEqualTo("v");

            assertThat(client.setIfAbsent("lock", "1", 30)).isTrue();
            assertThat(client.setIfAbsent("lock", "2", 30)).isFalse();
            assertThat(client.get("lock")).isEqualTo("1");

            assertThat(client.incr("counter")).isEqualTo(1L);
            assertThat(client.incr("counter")).isEqualTo(2L);
            assertThat(client.expire("counter", 10)).isTrue();

            Object eval = client.eval("return 1", List.of("k"), List.of("v"));
            assertThat(eval).isEqualTo(1L);

            client.del("k");
            assertThat(client.get("k")).isNull();
        }
    }

    @Test
    void disabledClientIsInertAndUnreachableFailsFast() {
        try (SimulationRedisClient disabled = new SimulationRedisClient(Map.of())) {
            assertThat(disabled.isEnabled()).isFalse();
            disabled.set("k", "v", 0);
            assertThat(disabled.get("k")).isNull();
            assertThat(disabled.getBytes("k")).isNull();
            assertThat(disabled.delete("k")).isFalse();
            assertThat(disabled.eval("return 1", List.of(), List.of())).isNull();
        }

        try (SimulationRedisClient unavailable = new SimulationRedisClient(
                Map.of(SimulationRedisClient.ENV_REDIS_HOST, "127.0.0.1",
                        SimulationRedisClient.ENV_REDIS_PORT, "1",
                        SimulationRedisClient.ENV_REDIS_TIMEOUT_MS, "100"))) {
            assertThatThrownBy(() -> unavailable.set("k", "v", 0))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("sim-redis unavailable");
        }
    }

    @Test
    void clusterFlagParsingIsCaseInsensitive() {
        assertThat(SimulationRedisClient.isClusterEnabled(Map.of("SC_SIM_CLUSTER_ENABLED", "true"))).isTrue();
        assertThat(SimulationRedisClient.isClusterEnabled(Map.of("SC_SIM_CLUSTER_ENABLED", "TRUE"))).isTrue();
        assertThat(SimulationRedisClient.isClusterEnabled(Map.of("SC_SIM_CLUSTER_ENABLED", "false"))).isFalse();
        assertThat(SimulationRedisClient.isClusterEnabled(Map.of())).isFalse();
    }
}
