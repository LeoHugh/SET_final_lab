package com.sconnect.simulation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sconnect.simulation.config.SimulationProperties;
import com.sconnect.simulation.model.SimulationContracts.SimTaskRequestMessage;
import com.sconnect.simulation.model.SimulationContracts.SimTaskResponseMessage;
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskStatus;
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskStatusView;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SimTaskOrchestratorClusterStateTest {

    private static final String TASK_ID = "2b9c9c33-0d4e-4f7f-9d8e-9c0a1b2c3d4e";
    private static final String OTHER_TASK_ID = "3c8d8d44-1e5f-4a7a-8e9f-0d1b2c3d4e5f";

    private final ObjectMapper objectMapper = new ObjectMapper();

    private SimTaskRequestMessage request(String taskId) throws Exception {
        String json = "{\"schemaVersion\":\"1.0\",\"messageId\":\"aaaaaaaa-1111-4222-8333-bbbbbbbbbbbb\","
                + "\"taskId\":\"" + taskId + "\",\"tenantId\":\"11111111-1111-4111-8111-111111111111\","
                + "\"requestedBy\":\"22222222-2222-4222-8222-222222222222\",\"traceId\":\"trace\",\"attempt\":1,"
                + "\"createdAt\":\"2026-12-30T00:00:00Z\",\"taskType\":\"N1_SECURITY_ANALYSIS\","
                + "\"model\":{\"modelId\":\"m\",\"sourceType\":\"BUILT_IN\",\"format\":\"XIIDM\","
                + "\"builtInCase\":\"IEEE_14\",\"objectKey\":\"simulation/models/m/model.xiidm\","
                + "\"sha256\":\"" + "a".repeat(64) + "\",\"sizeBytes\":100},\"parameters\":{\"mode\":\"AC\"}}";
        return objectMapper.readValue(json, SimTaskRequestMessage.class);
    }

    // N1 is disabled by default, so execution deterministically ends in a FAILED terminal without touching storage.
    private SimTaskOrchestrator orchestrator(SimTaskStateStore store, List<SimTaskResponseMessage> published,
                                             SharedStorageService storage, PowSyBlLoadFlowSolver solver) {
        return new SimTaskOrchestrator(storage, solver, published::add, objectMapper, new SimulationProperties(),
                new NetworkModelLoader(), new PowSyBlSecurityAnalysisSolver(solver), new PowSyBlDiagramGenerator(),
                null, store);
    }

    @Test
    void duplicateDeliveryReplaysTerminalMessageWithoutReexecuting() throws Exception {
        SimTaskStateStore store = new SimTaskStateStore(objectMapper, null);
        List<SimTaskResponseMessage> published = new CopyOnWriteArrayList<>();
        SharedStorageService storage = mock(SharedStorageService.class);
        PowSyBlLoadFlowSolver solver = mock(PowSyBlLoadFlowSolver.class);
        SimTaskOrchestrator orchestrator = orchestrator(store, published, storage, solver);
        SimTaskRequestMessage request = request(TASK_ID);

        SimTaskResponseMessage first = orchestrator.handleRequest(request);
        SimTaskResponseMessage replay = orchestrator.handleRequest(request);

        assertThat(first.status()).isEqualTo(SimulationTaskStatus.FAILED);
        assertThat(replay.messageId()).isEqualTo(first.messageId());
        assertThat(replay.status()).isEqualTo(SimulationTaskStatus.FAILED);
        assertThat(published).filteredOn(m -> m.status() == SimulationTaskStatus.FAILED).hasSize(2);
        verify(solver, never()).solve(any(), anyString(), anyString(), anyString(), any());
        assertThat(store.getView(TASK_ID)).isNotNull();
        assertThat(store.getView(TASK_ID).status()).isEqualTo(SimulationTaskStatus.FAILED);
        orchestrator.shutdown();
    }

    @Test
    void cancelMarkerIsPersistedAndConsumedExactlyOnceBeforeStart() throws Exception {
        SimTaskStateStore store = new SimTaskStateStore(objectMapper, null);
        List<SimTaskResponseMessage> published = new CopyOnWriteArrayList<>();
        SharedStorageService storage = mock(SharedStorageService.class);
        PowSyBlLoadFlowSolver solver = mock(PowSyBlLoadFlowSolver.class);
        SimTaskOrchestrator orchestrator = orchestrator(store, published, storage, solver);
        SimTaskRequestMessage request = request(TASK_ID);

        assertThat(orchestrator.requestCancel(TASK_ID)).isEqualTo("UNKNOWN");
        assertThat(store.isCancelled(TASK_ID)).isTrue();

        SimTaskResponseMessage cancelled = orchestrator.handleRequest(request);
        assertThat(cancelled.status()).isEqualTo(SimulationTaskStatus.CANCELLED);
        assertThat(store.isCancelled(TASK_ID)).isFalse();

        SimTaskResponseMessage replay = orchestrator.handleRequest(request);
        assertThat(replay.messageId()).isEqualTo(cancelled.messageId());
        verify(solver, never()).solve(any(), anyString(), anyString(), anyString(), any());
        orchestrator.shutdown();
    }

    @Test
    void sharedStorePersistsTerminalAndReleasesClaim() throws Exception {
        SimulationRedisClient redis = mock(SimulationRedisClient.class);
        when(redis.isEnabled()).thenReturn(true);
        Map<String, String> backing = new ConcurrentHashMap<>();
        when(redis.get(anyString())).thenAnswer(inv -> backing.get(inv.getArgument(0)));
        doAnswer(inv -> {
            backing.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(redis).set(anyString(), anyString(), anyInt());
        doAnswer(inv -> {
            backing.remove(inv.getArgument(0));
            return null;
        }).when(redis).del(anyString());
        when(redis.exists(anyString())).thenAnswer(inv -> backing.containsKey(inv.getArgument(0)));
        when(redis.setIfAbsent(anyString(), anyString(), anyInt()))
                .thenAnswer(inv -> backing.putIfAbsent(inv.getArgument(0), inv.getArgument(1)) == null);
        doAnswer(inv -> {
            String script = inv.getArgument(0);
            List<String> keys = inv.getArgument(1);
            List<String> args = inv.getArgument(2);
            if (SimTaskStateStore.CAS_DELETE_SCRIPT.equals(script)) {
                String current = backing.get(keys.get(0));
                if (current != null && current.equals(args.get(0))) {
                    backing.remove(keys.get(0));
                    return 1L;
                }
                return 0L;
            }
            if (SimTaskStateStore.CONSUME_SCRIPT.equals(script)) {
                return backing.remove(keys.get(0));
            }
            return null;
        }).when(redis).eval(anyString(), anyList(), anyList());

        SimTaskStateStore store = new SimTaskStateStore(objectMapper, redis);
        List<SimTaskResponseMessage> published = new CopyOnWriteArrayList<>();
        SharedStorageService storage = mock(SharedStorageService.class);
        PowSyBlLoadFlowSolver solver = mock(PowSyBlLoadFlowSolver.class);
        SimTaskOrchestrator orchestrator = orchestrator(store, published, storage, solver);
        SimTaskRequestMessage request = request(TASK_ID);

        SimTaskResponseMessage first = orchestrator.handleRequest(request);
        assertThat(first.status()).isEqualTo(SimulationTaskStatus.FAILED);
        assertThat(backing).containsKey(SimTaskStateStore.terminalKey(TASK_ID));
        assertThat(backing).doesNotContainKey(SimTaskStateStore.claimKey(TASK_ID));

        SimTaskResponseMessage replay = orchestrator.handleRequest(request);
        assertThat(replay.messageId()).isEqualTo(first.messageId());
        assertThat(store.getView(TASK_ID)).isInstanceOf(SimulationTaskStatusView.class);
        orchestrator.shutdown();
    }

    @Test
    void inFlightClaimOwnedByAnotherReplicaDefersDeliveryWithoutStealingClaim() throws Exception {
        SimulationRedisClient redis = mock(SimulationRedisClient.class);
        when(redis.isEnabled()).thenReturn(true);
        Map<String, String> backing = new ConcurrentHashMap<>();
        backing.put(SimTaskStateStore.claimKey(TASK_ID), "other-replica:token");
        when(redis.get(anyString())).thenAnswer(inv -> backing.get(inv.getArgument(0)));
        when(redis.exists(anyString())).thenAnswer(inv -> backing.containsKey(inv.getArgument(0)));
        when(redis.setIfAbsent(anyString(), anyString(), anyInt()))
                .thenAnswer(inv -> backing.putIfAbsent(inv.getArgument(0), inv.getArgument(1)) == null);
        when(redis.eval(anyString(), anyList(), anyList())).thenReturn(null);

        SimTaskStateStore store = new SimTaskStateStore(objectMapper, redis);
        List<SimTaskResponseMessage> published = new CopyOnWriteArrayList<>();
        SharedStorageService storage = mock(SharedStorageService.class);
        PowSyBlLoadFlowSolver solver = mock(PowSyBlLoadFlowSolver.class);
        SimTaskOrchestrator orchestrator = orchestrator(store, published, storage, solver);

        assertThatThrownBy(() -> orchestrator.handleRequest(request(TASK_ID)))
                .isInstanceOf(RetryableTaskException.class);
        assertThat(backing.get(SimTaskStateStore.claimKey(TASK_ID))).isEqualTo("other-replica:token");
        assertThat(published).isEmpty();
        orchestrator.shutdown();
    }

    @Test
    void sharedCancellationMarkerIsConsumedBeforeExecution() throws Exception {
        SimulationRedisClient redis = mock(SimulationRedisClient.class);
        when(redis.isEnabled()).thenReturn(true);
        Map<String, String> backing = new ConcurrentHashMap<>();
        backing.put(SimTaskStateStore.cancelKey(OTHER_TASK_ID), "1");
        when(redis.get(anyString())).thenAnswer(inv -> backing.get(inv.getArgument(0)));
        doAnswer(inv -> {
            backing.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(redis).set(anyString(), anyString(), anyInt());
        doAnswer(inv -> {
            backing.remove(inv.getArgument(0));
            return null;
        }).when(redis).del(anyString());
        when(redis.exists(anyString())).thenAnswer(inv -> backing.containsKey(inv.getArgument(0)));
        when(redis.setIfAbsent(anyString(), anyString(), anyInt()))
                .thenAnswer(inv -> backing.putIfAbsent(inv.getArgument(0), inv.getArgument(1)) == null);
        doAnswer(inv -> {
            String script = inv.getArgument(0);
            List<String> keys = inv.getArgument(1);
            if (SimTaskStateStore.CONSUME_SCRIPT.equals(script)) {
                return backing.remove(keys.get(0));
            }
            return 0L;
        }).when(redis).eval(anyString(), anyList(), anyList());

        SimTaskStateStore store = new SimTaskStateStore(objectMapper, redis);
        List<SimTaskResponseMessage> published = new CopyOnWriteArrayList<>();
        SharedStorageService storage = mock(SharedStorageService.class);
        PowSyBlLoadFlowSolver solver = mock(PowSyBlLoadFlowSolver.class);
        SimTaskOrchestrator orchestrator = orchestrator(store, published, storage, solver);

        SimTaskResponseMessage cancelled = orchestrator.handleRequest(request(OTHER_TASK_ID));
        assertThat(cancelled.status()).isEqualTo(SimulationTaskStatus.CANCELLED);
        assertThat(backing).doesNotContainKey(SimTaskStateStore.cancelKey(OTHER_TASK_ID));
        verify(solver, never()).solve(any(), anyString(), anyString(), anyString(), any());
        orchestrator.shutdown();
    }
}
