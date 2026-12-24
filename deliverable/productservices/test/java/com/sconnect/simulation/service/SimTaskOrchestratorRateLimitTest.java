package com.sconnect.simulation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sconnect.simulation.config.SimulationProperties;
import com.sconnect.simulation.model.SimulationContracts;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowRequestParameters;
import com.sconnect.simulation.model.SimulationContracts.ModelRef;
import com.sconnect.simulation.model.SimulationContracts.SimTaskRequestMessage;
import com.sconnect.simulation.model.SimulationContracts.SimTaskResponseMessage;
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskStatus;
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskType;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Sprint 3 PBI-14 / AC-14-4 & AC-13-8: verifies bounded ThreadPoolExecutor overflow reports
 * terminal FAILED + SIM-429-001 + QUEUE_FULL + retryable=true and exposes standard Micrometer gauges.
 */
class SimTaskOrchestratorRateLimitTest {

    @TempDir
    Path tempDir;

    @Test
    void boundedQueueOverflowReturnsFailedSim429001QueueFullAndRegistersGauges() throws Exception {
        SimulationProperties props = new SimulationProperties();
        props.setMaxConcurrent(1);
        props.setQueueCapacity(1);
        props.setRateLimitEnabled(true);
        props.setTimeoutEnabled(true);
        props.setTaskTimeoutSeconds(30);
        props.setStorageDir(tempDir.toString());

        SharedStorageService storage = new SharedStorageService(props);
        byte[] xiidm = new BuiltInCaseService().findCase("IEEE_14").orElseThrow().xiidmBytes();
        String key = "simulation/models/t1/m1/model.xiidm";
        Path target = tempDir.resolve(key);
        Files.createDirectories(target.getParent());
        Files.write(target, xiidm);
        String sha = SharedStorageService.sha256Hex(xiidm);

        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        PowSyBlLoadFlowSolver realSolver = new PowSyBlLoadFlowSolver();
        PowSyBlLoadFlowSolver blockingSolver = mock(PowSyBlLoadFlowSolver.class);
        when(blockingSolver.solve(any(byte[].class), any(String.class), any(String.class),
                any(String.class), any(LoadFlowRequestParameters.class))).thenAnswer(inv -> {
            entered.countDown();
            release.await(10, TimeUnit.SECONDS);
            return realSolver.solve((byte[]) inv.getArgument(0), (String) inv.getArgument(1),
                    (String) inv.getArgument(2), (String) inv.getArgument(3),
                    (LoadFlowRequestParameters) inv.getArgument(4));
        });

        List<SimTaskResponseMessage> published = new CopyOnWriteArrayList<>();
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        SimTaskOrchestrator orchestrator = new SimTaskOrchestrator(
                storage, blockingSolver, published::add, new ObjectMapper(), props,
                new NetworkModelLoader(), new PowSyBlSecurityAnalysisSolver(realSolver),
                new PowSyBlDiagramGenerator(), registry);

        assertThat(registry.find("executor.active.threads").tag("name", "simulation-solver").gauge()).isNotNull();
        assertThat(registry.find("executor.queued.tasks").tag("name", "simulation-solver").gauge()).isNotNull();

        ExecutorService callers = Executors.newFixedThreadPool(3);
        try {
            Future<SimTaskResponseMessage> f1 = callers.submit(() -> orchestrator.handleRequest(req(key, sha, xiidm.length)));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            Future<SimTaskResponseMessage> f2 = callers.submit(() -> orchestrator.handleRequest(req(key, sha, xiidm.length)));
            // Wait until task 2 occupies the 1-slot bounded queue
            long deadline = System.currentTimeMillis() + 3000;
            while (orchestrator.getQueuedTasks() < 1 && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            assertThat(orchestrator.getActiveThreads()).isEqualTo(1);
            assertThat(orchestrator.getQueuedTasks()).isEqualTo(1);

            // 3rd concurrent request overflows maxConcurrent(1) + queueCapacity(1) -> SIM-429-001 QUEUE_FULL
            SimTaskResponseMessage overflow = orchestrator.handleRequest(req(key, sha, xiidm.length));
            assertThat(overflow.status()).isEqualTo(SimulationTaskStatus.FAILED);
            assertThat(overflow.progressPercent()).isEqualTo(100);
            assertThat(overflow.error()).isNotNull();
            assertThat(overflow.error().code()).isEqualTo("SIM-429-001");
            assertThat(overflow.error().reason()).isEqualTo("QUEUE_FULL");
            assertThat(overflow.error().retryable()).isTrue();
            assertThat(overflow.result()).isNull();

            release.countDown();
            assertThat(f1.get(15, TimeUnit.SECONDS).status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
            assertThat(f2.get(15, TimeUnit.SECONDS).status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
            assertThat(orchestrator.getActiveThreads()).isZero();
            assertThat(orchestrator.getQueuedTasks()).isZero();
        } finally {
            release.countDown();
            orchestrator.shutdown();
            callers.shutdownNow();
        }
    }

    private static SimTaskRequestMessage req(String key, String sha, long size) {
        return new SimTaskRequestMessage(
                SimulationContracts.SCHEMA_VERSION,
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                1,
                Instant.now().toString(),
                SimulationTaskType.LOAD_FLOW,
                new ModelRef(UUID.randomUUID().toString(), "BUILT_IN", "XIIDM", "IEEE_14", key, sha, size),
                new LoadFlowRequestParameters("AC", 1e-6, 30, 1.0, null, null, 100.0, false, null));
    }
}
