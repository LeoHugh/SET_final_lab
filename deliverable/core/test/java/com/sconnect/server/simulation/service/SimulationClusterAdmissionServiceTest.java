// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorCode;
import com.sconnect.server.simulation.model.CoreSimulationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SimulationClusterAdmissionServiceTest {

    private static final UUID TENANT = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID USER = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID TASK = UUID.fromString("33333333-3333-3333-3333-333333333333");

    private CoreSimulationProperties properties;
    private SimulationInternalClient internalClient;
    private SimulationSharedRedisClient redis;
    private SimulationClusterAdmissionService service;

    @BeforeEach
    void setUp() {
        properties = new CoreSimulationProperties();
        properties.setClusterEnabled(true);
        properties.setMaxConcurrent(2);
        properties.setQueueCapacity(10);
        properties.setTaskTimeoutSeconds(60);
        internalClient = mock(SimulationInternalClient.class);
        when(internalClient.healthyReplicaCount()).thenReturn(2);
        redis = mock(SimulationSharedRedisClient.class);
        when(redis.isEnabled()).thenReturn(true);
        service = new SimulationClusterAdmissionService(properties, internalClient, redis);
    }

    @Test
    void isActiveWhenClusterEnabled() {
        assertThat(service.isActive()).isTrue();
        properties.setClusterEnabled(false);
        assertThat(new SimulationClusterAdmissionService(properties, internalClient, redis).isActive()).isFalse();
    }

    @Test
    void admitWithIdempotencyKeyReservesWithAtomicScript() {
        when(redis.eval(anyString(), anyList(), anyList()))
                .thenReturn(List.of("RESERVED", TASK.toString(), "1", "24"));

        SimulationClusterAdmissionService.AdmissionDecision decision =
                service.admit(TENANT, USER, SimulationClusterAdmissionService.ROUTE_SUBMIT_TASK,
                        "key-1", "payload-hash", TASK);

        assertThat(decision.isReserved()).isTrue();
        assertThat(decision.taskId()).isEqualTo(TASK);
        assertThat(decision.inFlight()).isEqualTo(1L);
        assertThat(decision.capacity()).isEqualTo(24L);

        ArgumentCaptor<List<String>> keys = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<List<String>> args = ArgumentCaptor.forClass(List.class);
        verify(redis).eval(anyString(), keys.capture(), args.capture());
        assertThat(keys.getValue().get(0)).isEqualTo("sc:sim:capacity:inflight");
        assertThat(keys.getValue().get(1))
                .contains(TENANT.toString())
                .contains(USER.toString())
                .contains(SimulationClusterAdmissionService.sha256Hex("key-1"));
        assertThat(args.getValue())
                .containsExactly(TASK.toString(), "payload-hash", "24",
                        args.getValue().get(3), args.getValue().get(4),
                        String.valueOf(SimulationClusterAdmissionService.IDEMPOTENCY_TTL_SECONDS),
                        String.valueOf(SimulationClusterAdmissionService.RESERVATION_TTL_SECONDS),
                        "1");
    }

    @Test
    void admitWithoutKeyNeverBindsIdempotency() {
        when(redis.eval(anyString(), anyList(), anyList()))
                .thenReturn(List.of("RESERVED", TASK.toString(), "1", "24"));

        service.admit(TENANT, USER, SimulationClusterAdmissionService.ROUTE_SUBMIT_TASK, null, "h", TASK);

        ArgumentCaptor<List<String>> args = ArgumentCaptor.forClass(List.class);
        verify(redis).eval(anyString(), anyList(), args.capture());
        assertThat(args.getValue().get(7)).isEqualTo("0");
    }

    @Test
    void hitReturnsPreviouslyBoundTaskId() {
        when(redis.eval(anyString(), anyList(), anyList()))
                .thenReturn(List.of("HIT", TASK.toString(), "0", "24"));

        SimulationClusterAdmissionService.AdmissionDecision decision =
                service.admit(TENANT, USER, Settings.ROUTE, "key-1", "same-hash", UUID.randomUUID());

        assertThat(decision.isHit()).isTrue();
        assertThat(decision.taskId()).isEqualTo(TASK);
    }

    @Test
    void conflictIsReportedForDifferentPayload() {
        when(redis.eval(anyString(), anyList(), anyList()))
                .thenReturn(List.of("CONFLICT", "", "0", "24"));

        SimulationClusterAdmissionService.AdmissionDecision decision =
                service.admit(TENANT, USER, Settings.ROUTE, "key-1", "other-hash", TASK);

        assertThat(decision.isConflict()).isTrue();
        assertThat(decision.taskId()).isNull();
    }

    @Test
    void fullReportsInFlightAndCapacity() {
        when(redis.eval(anyString(), anyList(), anyList()))
                .thenReturn(List.of("FULL", "", "24", "24"));

        SimulationClusterAdmissionService.AdmissionDecision decision =
                service.admit(TENANT, USER, Settings.ROUTE, null, "h", TASK);

        assertThat(decision.isFull()).isTrue();
        assertThat(decision.inFlight()).isEqualTo(24L);
        assertThat(decision.capacity()).isEqualTo(24L);
    }

    @Test
    void capacityScalesWithActualHealthyReplicas() {
        when(internalClient.healthyReplicaCount()).thenReturn(3);
        when(redis.eval(anyString(), anyList(), anyList()))
                .thenReturn(List.of("RESERVED", TASK.toString(), "1", "36"));

        SimulationClusterAdmissionService.AdmissionDecision decision =
                service.admit(TENANT, USER, Settings.ROUTE, null, "h", TASK);

        assertThat(decision.capacity()).isEqualTo(36L);
        ArgumentCaptor<List<String>> args = ArgumentCaptor.forClass(List.class);
        verify(redis).eval(anyString(), anyList(), args.capture());
        assertThat(args.getValue().get(2)).isEqualTo("36");
    }

    @Test
    void redisFailureFailsClosedWith503() {
        when(redis.eval(anyString(), anyList(), anyList()))
                .thenThrow(new IllegalStateException("sim-redis unavailable"));

        assertThatThrownBy(() -> service.admit(TENANT, USER, Settings.ROUTE, "k", "h", TASK))
                .isInstanceOf(CoreSimulationException.class)
                .satisfies(err -> {
                    CoreSimulationException e = (CoreSimulationException) err;
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.SERVICE_UNAVAILABLE);
                    assertThat(e.getHttpStatus()).isEqualTo(503);
                });
    }

    @Test
    void disabledRedisFailsClosedWithoutCallingScript() {
        when(redis.isEnabled()).thenReturn(false);

        assertThatThrownBy(() -> service.admit(TENANT, USER, Settings.ROUTE, "k", "h", TASK))
                .isInstanceOf(CoreSimulationException.class);
        verify(redis, never()).eval(anyString(), anyList(), anyList());
    }

    @Test
    void releaseSwallowsRedisErrors() {
        when(redis.eval(anyString(), anyList(), anyList()))
                .thenThrow(new IllegalStateException("down"));

        service.release(TASK);

        verify(redis).eval(anyString(), anyList(), anyList());
    }

    @Test
    void rollbackIdempotencyUsesTaskScopedScript() {
        service.rollbackIdempotency(TENANT, USER, Settings.ROUTE, "key-1", TASK);

        ArgumentCaptor<String> script = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<List<String>> keys = ArgumentCaptor.forClass(List.class);
        verify(redis).eval(script.capture(), keys.capture(), anyList());
        assertThat(script.getValue()).contains("HGET").contains("owner");
        assertThat(keys.getValue().get(0)).contains(SimulationClusterAdmissionService.sha256Hex("key-1"));
    }

    @Test
    void currentInFlightReadsHashLength() {
        when(redis.eval(anyString(), anyList(), anyList())).thenReturn(7L);
        assertThat(service.currentInFlight()).isEqualTo(7L);

        when(redis.eval(anyString(), anyList(), anyList())).thenThrow(new IllegalStateException("down"));
        assertThat(service.currentInFlight()).isZero();
    }

    @Test
    void normalizeKeyAndPayloadHashAreStable() {
        assertThat(SimulationClusterAdmissionService.normalizeKey(null)).isNull();
        assertThat(SimulationClusterAdmissionService.normalizeKey("   ")).isNull();
        assertThat(SimulationClusterAdmissionService.normalizeKey(" abc ")).isEqualTo("abc");
        assertThat(SimulationClusterAdmissionService.pipelineHash("{\"a\":1}"))
                .isEqualTo(SimulationClusterAdmissionService.pipelineHash("{\"a\":1}"))
                .isNotEqualTo(SimulationClusterAdmissionService.pipelineHash("{\"a\":2}"));
        assertThat(SimulationClusterAdmissionService.sha256Hex("abc")).hasSize(64);
    }

    private static final class Settings {
        static final String ROUTE = SimulationClusterAdmissionService.ROUTE_SUBMIT_TASK;
    }
}
