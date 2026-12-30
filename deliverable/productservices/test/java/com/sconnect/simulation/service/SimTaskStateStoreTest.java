package com.sconnect.simulation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sconnect.simulation.config.SimulationProperties;
import com.sconnect.simulation.model.SimulationContracts.SimTaskResponseMessage;
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskStatus;
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskStatusView;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SimTaskStateStoreTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private static SimTaskResponseMessage terminal(String taskId, String messageId) {
        return new SimTaskResponseMessage("1.0", messageId, taskId, "11111111-1111-4111-8111-111111111111",
                "trace", 1, SimulationTaskStatus.SUCCEEDED, 100, "2026-12-30T00:00:02Z",
                "2026-12-30T00:00:01Z", "2026-12-30T00:00:02Z", 1000L, null, null, null);
    }

    @Test
    void localModeKeepsTerminalViewCancelAndClaimSemantics() {
        SimTaskStateStore store = new SimTaskStateStore(objectMapper, null);
        assertThat(store.isShared()).isFalse();

        SimTaskResponseMessage message = terminal("t1", "m1");
        assertThat(store.getTerminal("t1")).isNull();
        store.putTerminal(message);
        assertThat(store.getTerminal("t1").messageId()).isEqualTo("m1");
        store.putTerminal(terminal("t1", "m2"));
        assertThat(store.getTerminal("t1").messageId()).isEqualTo("m2");

        SimulationTaskStatusView view = new SimulationTaskStatusView("t1", SimulationTaskStatus.RUNNING, 10,
                "2026-12-30T00:00:01Z", null);
        store.putView(view);
        assertThat(store.getView("t1").status()).isEqualTo(SimulationTaskStatus.RUNNING);

        assertThat(store.isCancelled("t1")).isFalse();
        store.markCancelled("t1");
        assertThat(store.isCancelled("t1")).isTrue();
        assertThat(store.consumeCancelled("t1")).isTrue();
        assertThat(store.consumeCancelled("t1")).isFalse();
        store.markCancelled("t1");
        store.clearCancelled("t1");
        assertThat(store.isCancelled("t1")).isFalse();

        assertThat(store.tryClaim("t1", "node-a", 10)).isTrue();
        assertThat(store.tryClaim("t1", "node-b", 10)).isFalse();
        assertThat(store.ownsClaim("t1", "node-a")).isTrue();
        assertThat(store.releaseClaim("t1", "node-b")).isFalse();
        assertThat(store.releaseClaim("t1", "node-a")).isTrue();
        assertThat(store.tryClaim("t1", "node-b", 10)).isTrue();
        store.close();
    }

    @Test
    void fromEnvironmentStaysLocalWithoutClusterFlagAndBuildsSharedStoreWithFlag() {
        SimTaskStateStore local = SimTaskStateStore.fromEnvironment(objectMapper, new SimulationProperties(), Map.of());
        assertThat(local.isShared()).isFalse();
        local.close();

        Map<String, String> env = new HashMap<>();
        env.put("SC_SIM_CLUSTER_ENABLED", "true");
        env.put("SC_SIM_REDIS_HOST", "127.0.0.1");
        env.put("SC_SIM_REDIS_PORT", "6399");
        SimTaskStateStore shared = SimTaskStateStore.fromEnvironment(objectMapper, new SimulationProperties(), env);
        assertThat(shared.isShared()).isTrue();
        shared.close();

        SimTaskStateStore propDriven = SimTaskStateStore.fromEnvironment(objectMapper, new SimulationProperties(), Map.of());
        assertThat(propDriven.isShared()).isFalse();
        propDriven.close();
    }

    @Test
    void sharedModeRoundTripsTerminalAndViewThroughRedisWithTtl() {
        SimulationRedisClient redis = mock(SimulationRedisClient.class);
        when(redis.isEnabled()).thenReturn(true);
        Map<String, String> backing = new HashMap<>();
        when(redis.get(anyString())).thenAnswer(inv -> backing.get(inv.getArgument(0)));
        doAnswer(inv -> {
            backing.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(redis).set(anyString(), anyString(), anyInt());
        SimTaskStateStore store = new SimTaskStateStore(objectMapper, redis);

        store.putTerminal(terminal("t1", "m1"));
        verify(redis).set(SimTaskStateStore.terminalKey("t1"), backing.get(SimTaskStateStore.terminalKey("t1")),
                SimTaskStateStore.TERMINAL_TTL_SECONDS);
        assertThat(store.getTerminal("t1").messageId()).isEqualTo("m1");

        store.putView(new SimulationTaskStatusView("t1", SimulationTaskStatus.SUCCEEDED, 100,
                "2026-12-30T00:00:02Z", null));
        assertThat(store.getView("t1").status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        verify(redis).set(SimTaskStateStore.viewKey("t1"), backing.get(SimTaskStateStore.viewKey("t1")),
                SimTaskStateStore.VIEW_TTL_SECONDS);
        store.close();
    }

    @Test
    void sharedModeUsesAtomicRedisOperationsForCancelAndClaim() {
        SimulationRedisClient redis = mock(SimulationRedisClient.class);
        when(redis.isEnabled()).thenReturn(true);
        when(redis.setIfAbsent(anyString(), anyString(), anyInt())).thenReturn(true, false);
        when(redis.exists(SimTaskStateStore.cancelKey("t1"))).thenReturn(true);
        when(redis.eval(anyString(), anyList(), anyList())).thenReturn("1", null, 1L, 0L);
        Map<String, String> backing = new HashMap<>();
        SimTaskStateStore store = new SimTaskStateStore(objectMapper, redis);

        store.markCancelled("t1");
        verify(redis).set(SimTaskStateStore.cancelKey("t1"), "1", SimTaskStateStore.CANCEL_TTL_SECONDS);
        assertThat(store.isCancelled("t1")).isTrue();
        assertThat(store.consumeCancelled("t1")).isTrue();
        assertThat(store.consumeCancelled("t1")).isFalse();

        assertThat(store.tryClaim("t1", "node-a", 30)).isTrue();
        verify(redis).setIfAbsent(SimTaskStateStore.claimKey("t1"), "node-a", 30);
        assertThat(store.tryClaim("t1", "node-b", 30)).isFalse();
        assertThat(store.releaseClaim("t1", "node-a")).isTrue();
        assertThat(store.releaseClaim("t1", "node-a")).isFalse();
        assertThat(backing).isEmpty();
        store.close();
    }

    @Test
    void sharedModeFailsClosedWhenRedisIsUnavailable() {
        SimulationRedisClient redis = mock(SimulationRedisClient.class);
        when(redis.isEnabled()).thenReturn(true);
        when(redis.get(anyString())).thenThrow(new IllegalStateException("sim-redis unavailable"));
        SimTaskStateStore store = new SimTaskStateStore(objectMapper, redis);

        assertThatThrownBy(() -> store.getTerminal("t1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("sim-redis unavailable");
    }
}
