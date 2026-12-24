package com.sconnect.simulation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sconnect.simulation.config.SimulationProperties;
import com.sconnect.simulation.model.SimulationContracts;
import com.sconnect.simulation.model.SimulationContracts.EngineMetadata;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowMode;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowRequestParameters;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowResultDto;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowSummary;
import com.sconnect.simulation.model.SimulationContracts.ModelRef;
import com.sconnect.simulation.model.SimulationContracts.SimTaskRequestMessage;
import com.sconnect.simulation.model.SimulationContracts.SimTaskResponseMessage;
import com.sconnect.simulation.model.SimulationContracts.SimulationResult;
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskStatus;
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskType;
import com.sconnect.simulation.model.SimulationContracts.VoltageLimitsDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SimTaskOrchestratorTest {

    private static final String TASK_ID = "2b9c9c33-0d4e-4f7f-9d8e-9c0a1b2c3d4e";
    private static final String TENANT_ID = "11111111-1111-4111-8111-111111111111";
    private static final String MODEL_ID = "7f1d6e2a-3a2b-4c5d-8e9f-0a1b2c3d4e5f";
    private static final String OBJECT_KEY = "simulation/models/" + TENANT_ID + "/" + MODEL_ID + "/model.xiidm";

    @TempDir
    Path storageRoot;

    private SharedStorageService storage;
    private List<SimTaskResponseMessage> published;
    private BuiltInCaseService cases;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        storage = new SharedStorageService(storageRoot);
        published = new ArrayList<>();
        cases = new BuiltInCaseService();
    }

    private SimulationProperties properties(int maxConcurrent) {
        SimulationProperties properties = new SimulationProperties();
        properties.setMaxConcurrent(maxConcurrent);
        properties.setStorageDir(storageRoot.toString());
        return properties;
    }

    private String storeIeee14Model() {
        byte[] bytes = cases.findCase("IEEE_14").orElseThrow().xiidmBytes();
        storage.write(OBJECT_KEY, bytes);
        return SharedStorageService.sha256Hex(bytes);
    }

    private SimTaskRequestMessage request(String sha256, LoadFlowRequestParameters parameters) {
        int size = cases.findCase("IEEE_14").orElseThrow().xiidmBytes().length;
        return request("BUILT_IN", "XIIDM", "IEEE_14", OBJECT_KEY, sha256, size, parameters);
    }

    private SimTaskRequestMessage request(String sourceType,
                                          String format,
                                          String builtInCase,
                                          String objectKey,
                                          String sha256,
                                          long sizeBytes,
                                          LoadFlowRequestParameters parameters) {
        ModelRef model = new ModelRef(MODEL_ID, sourceType, format, builtInCase, objectKey, sha256, sizeBytes);
        return new SimTaskRequestMessage(
                "1.0",
                "aaaaaaaa-1111-4222-8333-bbbbbbbbbbbb",
                TASK_ID,
                TENANT_ID,
                "22222222-2222-4222-8222-222222222222",
                "4bf92f3577b34da6a3ce929d0e0e4736",
                1,
                "2026-12-22T08:00:00Z",
                SimulationTaskType.LOAD_FLOW,
                model,
                parameters);
    }

    private static LoadFlowRequestParameters ac(int maxIterations) {
        return new LoadFlowRequestParameters("AC", 1e-6, maxIterations, 1.0, null,
                new VoltageLimitsDto(0.9, 1.1), 100.0, false, "SLD");
    }

    @Test
    void publishesRunningThenSucceededAndWritesResultFileWithMatchingSha() throws Exception {
        String sha = storeIeee14Model();
        SimTaskOrchestrator orchestrator = new SimTaskOrchestrator(
                storage, new PowSyBlLoadFlowSolver(), published::add, objectMapper, properties(2));

        SimTaskResponseMessage terminal = orchestrator.handleRequest(request(sha, ac(30)));

        assertThat(published).hasSize(2);
        SimTaskResponseMessage running = published.get(0);
        assertThat(running.status()).isEqualTo(SimulationTaskStatus.RUNNING);
        assertThat(running.progressPercent()).isEqualTo(10);
        assertThat(running.startedAt()).isNotNull();
        assertThat(running.finishedAt()).isNull();
        assertThat(running.durationMs()).isNull();
        assertThat(running.result()).isNull();
        assertThat(running.error()).isNull();
        assertThat(running.schemaVersion()).isEqualTo("1.0");
        assertThat(running.taskId()).isEqualTo(TASK_ID);
        assertThat(running.engine().solverName()).isEqualTo("open-loadflow");

        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        assertThat(terminal.progressPercent()).isEqualTo(100);
        assertThat(terminal.finishedAt()).isNotNull();
        assertThat(terminal.durationMs()).isNotNull().isGreaterThanOrEqualTo(0L);
        assertThat(terminal.error()).isNull();
        assertThat(terminal.result()).isNotNull();
        assertThat(terminal.result().resultObjectKey()).isEqualTo("simulation/results/" + TASK_ID + "/result.json");
        assertThat(terminal.result().summary().converged()).isTrue();
        assertThat(terminal.result().summary().totalLossMw()).isCloseTo(13.393272, within(1e-4));
        assertThat(terminal.result().summary().violationCount()).isZero();

        Path resultFile = storageRoot.resolve(terminal.result().resultObjectKey());
        byte[] resultBytes = Files.readAllBytes(resultFile);
        assertThat(SharedStorageService.sha256Hex(resultBytes)).isEqualTo(terminal.result().resultSha256());

        SimulationResult parsed = objectMapper.readValue(resultBytes, SimulationResult.class);
        assertThat(parsed.taskId()).isEqualTo(TASK_ID);
        assertThat(parsed.taskType()).isEqualTo(SimulationTaskType.LOAD_FLOW);
        assertThat(parsed.modelSha256()).isEqualTo(sha);
        assertThat(parsed.loadFlow().summary().busCount()).isEqualTo(14);

        var status = orchestrator.getStatus(TASK_ID).orElseThrow();
        assertThat(status.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        assertThat(status.progressPercent()).isEqualTo(100);
    }

    @Test
    void repeatedTaskIdReplaysTerminalEventWithoutSolvingAgain() throws Exception {
        String sha = storeIeee14Model();
        PowSyBlLoadFlowSolver solver = mock(PowSyBlLoadFlowSolver.class);
        SimulationResult stubResult = new SimulationResult(
                "1.0",
                TASK_ID,
                SimulationTaskType.LOAD_FLOW,
                MODEL_ID,
                sha,
                "2026-12-22T08:00:02Z",
                new EngineMetadata("7.5.0", "open-loadflow", "3.0.2", "25"),
                new LoadFlowResultDto(LoadFlowMode.AC, true, 3,
                        new LoadFlowSummary(272.393272, 259.0, 13.393272, 14, 20),
                        List.of(), List.of()),
                null,
                List.of(),
                null);
        when(solver.solve(any(byte[].class), anyString(), anyString(), anyString(), any())).thenReturn(stubResult);

        SimTaskOrchestrator orchestrator = new SimTaskOrchestrator(
                storage, solver, published::add, objectMapper, properties(2));
        SimTaskRequestMessage request = request(sha, ac(30));

        SimTaskResponseMessage first = orchestrator.handleRequest(request);
        SimTaskResponseMessage second = orchestrator.handleRequest(request);

        verify(solver, times(1)).solve(any(byte[].class), anyString(), anyString(), anyString(), any());
        assertThat(first.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        assertThat(second.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        assertThat(second.result().resultObjectKey()).isEqualTo(first.result().resultObjectKey());
        assertThat(second.result().resultSha256()).isEqualTo(first.result().resultSha256());
        // RUNNING, SUCCEEDED, replayed SUCCEEDED
        assertThat(published).hasSize(3);
        assertThat(published.get(2).status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
    }

    @Test
    void nonConvergedTaskEndsFailedWithSim422001AndNoResultFile() {
        String sha = storeIeee14Model();
        SimTaskOrchestrator orchestrator = new SimTaskOrchestrator(
                storage, new PowSyBlLoadFlowSolver(), published::add, objectMapper, properties(2));

        SimTaskResponseMessage terminal = orchestrator.handleRequest(request(sha, ac(1)));

        assertThat(published).hasSize(2);
        assertThat(published.get(0).status()).isEqualTo(SimulationTaskStatus.RUNNING);
        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.FAILED);
        assertThat(terminal.progressPercent()).isEqualTo(100);
        assertThat(terminal.result()).isNull();
        assertThat(terminal.error()).isNotNull();
        assertThat(terminal.error().code()).isEqualTo("SIM-422-001");
        assertThat(terminal.error().reason()).isEqualTo("MAX_ITERATION_REACHED");
        assertThat(terminal.error().retryable()).isFalse();
        Path resultFile = storageRoot.resolve("simulation/results/" + TASK_ID + "/result.json");
        assertThat(Files.exists(resultFile)).isFalse();
        assertThat(orchestrator.getStatus(TASK_ID).orElseThrow().error().code()).isEqualTo("SIM-422-001");
    }

    @Test
    void sha256MismatchEndsFailedWithSim400003() {
        storeIeee14Model();
        SimTaskOrchestrator orchestrator = new SimTaskOrchestrator(
                storage, new PowSyBlLoadFlowSolver(), published::add, objectMapper, properties(2));

        SimTaskResponseMessage terminal = orchestrator.handleRequest(request("f".repeat(64), ac(30)));

        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.FAILED);
        assertThat(terminal.error().code()).isEqualTo("SIM-400-003");
        assertThat(terminal.error().reason()).isEqualTo("INVALID_MODEL");
        Path resultFile = storageRoot.resolve("simulation/results/" + TASK_ID + "/result.json");
        assertThat(Files.exists(resultFile)).isFalse();
    }

    @Test
    void nonLoadFlowTaskTypeIsRejectedAsFailed() {
        String sha = storeIeee14Model();
        SimTaskOrchestrator orchestrator = new SimTaskOrchestrator(
                storage, new PowSyBlLoadFlowSolver(), published::add, objectMapper, properties(2));
        ModelRef model = new ModelRef(MODEL_ID, "BUILT_IN", "XIIDM", "IEEE_14", OBJECT_KEY, sha, 100);
        SimTaskRequestMessage request = new SimTaskRequestMessage(
                "1.0", "m", TASK_ID, TENANT_ID, "u", "trace", 1, "2026-12-22T08:00:00Z",
                SimulationTaskType.N1_SECURITY_ANALYSIS, model, ac(30));

        SimTaskResponseMessage terminal = orchestrator.handleRequest(request);

        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.FAILED);
        assertThat(terminal.error().code()).isEqualTo("SIM-501-001");
    }

    // --- PBI-07 / Slice 1A: UPLOAD model branch through NetworkModelLoader ---

    private static final String MATPOWER_3BUS = """
            mpc.baseMVA = 100;
            mpc.bus = [
              1 3 0 0 0 0 1 1 0 230 1 1.1 0.9;
              2 1 20 10 0 0 1 1 0 230 1 1.1 0.9;
              3 2 0 0 0 0 1 1 0 115 1 1.1 0.9;
            ];
            mpc.gen = [
              1 30 0 100 -100 1.00 100 1 100 0;
              3 10 0 100 -100 1.02 100 1 50 0;
            ];
            mpc.branch = [
              1 2 0.01 0.10 0.02 100 100 100 0    0 1 -360 360;
              1 3 0.00 0.05 0.00 100 100 100 0.95 0 1 -360 360;
            ];
            """;

    private SimTaskOrchestrator uploadOrchestrator() {
        return new SimTaskOrchestrator(storage, new PowSyBlLoadFlowSolver(), published::add,
                objectMapper, properties(2), new NetworkModelLoader());
    }

    @Test
    void uploadXiidmTaskLoadsThroughNetworkModelLoaderAndSucceeds() throws Exception {
        String sha = storeIeee14Model();
        long size = cases.findCase("IEEE_14").orElseThrow().xiidmBytes().length;
        SimTaskOrchestrator orchestrator = uploadOrchestrator();

        SimTaskResponseMessage terminal = orchestrator.handleRequest(
                request("UPLOAD", "XIIDM", null, OBJECT_KEY, sha, size, ac(30)));

        assertThat(published).hasSize(2);
        assertThat(published.get(0).status()).isEqualTo(SimulationTaskStatus.RUNNING);
        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        assertThat(terminal.error()).isNull();
        assertThat(terminal.result().summary().converged()).isTrue();
        assertThat(terminal.result().summary().busCount()).isEqualTo(14);
        assertThat(terminal.result().summary().branchCount()).isEqualTo(20);
        assertThat(terminal.result().summary().totalLossMw()).isCloseTo(13.393272, within(1e-4));

        byte[] resultBytes = Files.readAllBytes(storageRoot.resolve(terminal.result().resultObjectKey()));
        assertThat(SharedStorageService.sha256Hex(resultBytes)).isEqualTo(terminal.result().resultSha256());
        SimulationResult parsed = objectMapper.readValue(resultBytes, SimulationResult.class);
        assertThat(parsed.modelSha256()).isEqualTo(sha);
        assertThat(parsed.loadFlow().summary().busCount()).isEqualTo(14);
        assertThat(orchestrator.getStatus(TASK_ID).orElseThrow().status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
    }

    @Test
    void uploadMatpowerTaskWithTransformerSucceedsThroughNetworkLoader() {
        byte[] bytes = MATPOWER_3BUS.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String key = "simulation/models/" + TENANT_ID + "/" + MODEL_ID + "/model.m";
        storage.write(key, bytes);
        String sha = SharedStorageService.sha256Hex(bytes);
        SimTaskOrchestrator orchestrator = uploadOrchestrator();

        SimTaskResponseMessage terminal = orchestrator.handleRequest(
                request("UPLOAD", "MATPOWER", null, key, sha, bytes.length, ac(30)));

        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        assertThat(terminal.error()).isNull();
        assertThat(terminal.result().summary().busCount()).isEqualTo(3);
        assertThat(terminal.result().summary().branchCount()).isEqualTo(2);
        assertThat(terminal.result().summary().totalLoadMw()).isCloseTo(20.0, within(1e-4));
    }

    @Test
    void uploadTaskWithTamperedStoredBytesFailsWithSim400003AndNoResultFile() {
        byte[] bytes = cases.findCase("IEEE_14").orElseThrow().xiidmBytes();
        String declaredSha = SharedStorageService.sha256Hex(bytes);
        byte[] tampered = bytes.clone();
        tampered[tampered.length - 1] = (byte) (tampered[tampered.length - 1] ^ 0x01);
        storage.write(OBJECT_KEY, tampered);
        SimTaskOrchestrator orchestrator = uploadOrchestrator();

        SimTaskResponseMessage terminal = orchestrator.handleRequest(
                request("UPLOAD", "XIIDM", null, OBJECT_KEY, declaredSha, bytes.length, ac(30)));

        assertThat(published).hasSize(2);
        assertThat(published.get(0).status()).isEqualTo(SimulationTaskStatus.RUNNING);
        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.FAILED);
        assertThat(terminal.progressPercent()).isEqualTo(100);
        assertThat(terminal.result()).isNull();
        assertThat(terminal.error()).isNotNull();
        assertThat(terminal.error().code()).isEqualTo("SIM-400-003");
        assertThat(terminal.error().reason()).isEqualTo("INVALID_MODEL");
        assertThat(terminal.error().retryable()).isFalse();
        assertThat(Files.exists(storageRoot.resolve("simulation/results/" + TASK_ID + "/result.json"))).isFalse();
        assertThat(orchestrator.getStatus(TASK_ID).orElseThrow().error().code()).isEqualTo("SIM-400-003");
    }

    @Test
    void uploadTaskWithMissingReferenceFieldsFailsWithSim400003() {
        String sha = storeIeee14Model();
        SimTaskOrchestrator missingKeyOrchestrator = uploadOrchestrator();
        SimTaskResponseMessage missingKey = missingKeyOrchestrator.handleRequest(
                request("UPLOAD", "XIIDM", null, "  ", sha, 100, ac(30)));
        assertThat(missingKey.status()).isEqualTo(SimulationTaskStatus.FAILED);
        assertThat(missingKey.error().code()).isEqualTo("SIM-400-003");
        assertThat(missingKey.error().reason()).isEqualTo("INVALID_MODEL");
        assertThat(missingKey.result()).isNull();

        SimTaskOrchestrator missingShaOrchestrator = uploadOrchestrator();
        SimTaskResponseMessage missingSha = missingShaOrchestrator.handleRequest(
                request("UPLOAD", "XIIDM", null, OBJECT_KEY, "  ", 100, ac(30)));
        assertThat(missingSha.status()).isEqualTo(SimulationTaskStatus.FAILED);
        assertThat(missingSha.error().code()).isEqualTo("SIM-400-003");
        assertThat(missingSha.error().reason()).isEqualTo("INVALID_MODEL");
        assertThat(Files.exists(storageRoot.resolve("simulation/results/" + TASK_ID + "/result.json"))).isFalse();
    }

    @Test
    void uploadTaskWithUnsupportedFormatFailsWithSim400003() {
        String sha = storeIeee14Model();
        long size = cases.findCase("IEEE_14").orElseThrow().xiidmBytes().length;
        SimTaskOrchestrator orchestrator = uploadOrchestrator();

        SimTaskResponseMessage terminal = orchestrator.handleRequest(
                request("UPLOAD", "CGMES", null, OBJECT_KEY, sha, size, ac(30)));

        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.FAILED);
        assertThat(terminal.error().code()).isEqualTo("SIM-400-003");
        assertThat(terminal.error().reason()).isEqualTo("INVALID_MODEL");
        assertThat(terminal.error().retryable()).isFalse();
        assertThat(terminal.result()).isNull();
    }
}
