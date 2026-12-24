package com.sconnect.simulation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.powsybl.iidm.network.Branch;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.serde.NetworkSerDe;
import com.sconnect.simulation.config.SimulationProperties;
import com.sconnect.simulation.model.SimulationContracts;
import com.sconnect.simulation.model.SimulationContracts.ContingencySpec;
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
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskStatusView;
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskType;
import com.sconnect.simulation.model.SimulationContracts.TaskResultSummary;
import com.sconnect.simulation.model.SimulationContracts.VoltageLimitsDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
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
        published = new CopyOnWriteArrayList<>();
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

    private String storeModel(String caseCode) {
        byte[] bytes = cases.findCase(caseCode).orElseThrow().xiidmBytes();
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

    // --- PBI-09 / Slice 2A: N1_SECURITY_ANALYSIS orchestration ---

    private SimTaskRequestMessage n1Request(String sha256,
                                             long sizeBytes,
                                             LoadFlowRequestParameters parameters) {
        ModelRef model = new ModelRef(MODEL_ID, "BUILT_IN", "XIIDM", "IEEE_30",
                OBJECT_KEY, sha256, sizeBytes);
        return new SimTaskRequestMessage(
                "1.0",
                "aaaaaaaa-1111-4222-8333-bbbbbbbbbbbb",
                TASK_ID,
                TENANT_ID,
                "22222222-2222-4222-8222-222222222222",
                "4bf92f3577b34da6a3ce929d0e0e4736",
                1,
                "2026-12-22T08:00:00Z",
                SimulationTaskType.N1_SECURITY_ANALYSIS,
                model,
                parameters);
    }

    private static LoadFlowRequestParameters acContingencies(double branchLimit,
                                                             List<ContingencySpec> contingencies) {
        return new LoadFlowRequestParameters("AC", 1e-6, 30, 1.0, null,
                new VoltageLimitsDto(0.9, 1.1), branchLimit, false, "SLD",
                List.of(), contingencies);
    }

    private static List<ContingencySpec> fortyIeee30Contingencies() {
        byte[] bytes = new BuiltInCaseService().findCase("IEEE_30").orElseThrow().xiidmBytes();
        Network network = NetworkSerDe.read(new ByteArrayInputStream(bytes));
        List<String> branchIds = network.getBranchStream()
                .map(Branch::getId)
                .filter(id -> !"L1-2-1".equals(id))
                .sorted()
                .toList();
        assertThat(branchIds).hasSize(40);
        List<ContingencySpec> contingencies = new ArrayList<>();
        for (int i = 0; i < branchIds.size(); i++) {
            contingencies.add(new ContingencySpec(
                    String.format("C-%03d", i + 1), "BRANCH", branchIds.get(i)));
        }
        return contingencies;
    }

    @Test
    void n1SecurityAnalysisFortyContingenciesParsesModelOnceAndPublishesConsistentSummary() throws Exception {
        String sha = storeModel("IEEE_30");
        long size = cases.findCase("IEEE_30").orElseThrow().xiidmBytes().length;
        NetworkModelLoader modelLoader = spy(new NetworkModelLoader());
        PowSyBlLoadFlowSolver loadFlowSolver = new PowSyBlLoadFlowSolver();
        PowSyBlSecurityAnalysisSolver securityAnalysisSolver = new PowSyBlSecurityAnalysisSolver(loadFlowSolver);
        SimulationProperties properties = properties(2);
        properties.setN1Enabled(true);
        SimTaskOrchestrator orchestrator = new SimTaskOrchestrator(
                storage, loadFlowSolver, published::add, objectMapper, properties,
                modelLoader, securityAnalysisSolver);
        List<ContingencySpec> contingencies = fortyIeee30Contingencies();

        SimTaskResponseMessage terminal = orchestrator.handleRequest(
                n1Request(sha, size, acContingencies(50.0, contingencies)));

        verify(modelLoader, times(1)).load(any(), any());
        assertThat(securityAnalysisSolver.modelParseCount()).isEqualTo(1);
        assertThat(published).hasSize(2);
        assertThat(published.get(0).status()).isEqualTo(SimulationTaskStatus.RUNNING);
        assertThat(published.get(1).status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        assertThat(terminal.progressPercent()).isEqualTo(100);
        assertThat(terminal.error()).isNull();
        assertThat(terminal.engine().powsyblVersion()).isEqualTo("7.5.0");
        assertThat(terminal.engine().solverName()).isEqualTo("open-loadflow");
        assertThat(terminal.engine().solverVersion()).isEqualTo("3.0.2");
        assertThat(terminal.engine().jvmVersion()).isEqualTo("25");
        assertThat(terminal.result()).isNotNull();
        assertThat(terminal.result().resultObjectKey())
                .isEqualTo("simulation/results/" + TASK_ID + "/result.json");

        Path resultFile = storageRoot.resolve(terminal.result().resultObjectKey());
        byte[] resultBytes = Files.readAllBytes(resultFile);
        assertThat(SharedStorageService.sha256Hex(resultBytes))
                .isEqualTo(terminal.result().resultSha256());
        SimulationResult parsed = objectMapper.readValue(resultBytes, SimulationResult.class);

        assertThat(parsed.taskType()).isEqualTo(SimulationTaskType.N1_SECURITY_ANALYSIS);
        assertThat(parsed.modelSha256()).isEqualTo(sha);
        assertThat(parsed.securityAnalysis()).isNotNull();
        assertThat(parsed.securityAnalysis().baseCase().converged()).isTrue();
        var securitySummary = parsed.securityAnalysis().summary();
        assertThat(securitySummary.contingencyCount()).isEqualTo(40);
        assertThat(securitySummary.convergedCount() + securitySummary.nonConvergedCount()
                + securitySummary.islandedCount() + securitySummary.skippedCount()).isEqualTo(40);
        assertThat(parsed.securityAnalysis().contingencies()).hasSize(40);
        assertThat(parsed.securityAnalysis().contingencies().get(0).contingencyId()).isEqualTo("C-001");
        assertThat(parsed.securityAnalysis().contingencies().get(39).contingencyId()).isEqualTo("C-040");
        assertThat(securitySummary.violationCount()).isEqualTo(parsed.violations().size());
        assertThat(securitySummary.islandedCount()).isEqualTo(3);
        assertThat(securitySummary.nonConvergedCount()).isZero();

        TaskResultSummary summary = terminal.result().summary();
        assertThat(summary.converged()).isTrue();
        assertThat(summary.contingencyCount()).isEqualTo(40);
        assertThat(summary.failedContingencyCount()).isEqualTo(3);
        assertThat(summary.failedContingencyCount()).isEqualTo(
                securitySummary.nonConvergedCount() + securitySummary.islandedCount());
        assertThat(summary.violationCount()).isEqualTo(parsed.violations().size());
        assertThat(summary.violationCount()).isEqualTo(securitySummary.violationCount());
        assertThat(summary.busCount()).isEqualTo(30);
        assertThat(summary.branchCount()).isEqualTo(41);
        assertThat(orchestrator.getStatus(TASK_ID).orElseThrow().status())
                .isEqualTo(SimulationTaskStatus.SUCCEEDED);
    }

    @Test
    void n1SecurityAnalysisIsRejectedWithSim501001WhenN1FlagIsDisabled() {
        String sha = storeModel("IEEE_30");
        long size = cases.findCase("IEEE_30").orElseThrow().xiidmBytes().length;
        NetworkModelLoader modelLoader = spy(new NetworkModelLoader());
        SimulationProperties properties = properties(2);
        properties.setN1Enabled(false);
        PowSyBlLoadFlowSolver disabledFlagSolver = new PowSyBlLoadFlowSolver();
        SimTaskOrchestrator orchestrator = new SimTaskOrchestrator(
                storage, disabledFlagSolver, published::add, objectMapper, properties,
                modelLoader, new PowSyBlSecurityAnalysisSolver(disabledFlagSolver));
        List<ContingencySpec> contingencies = List.of(
                new ContingencySpec("C-001", "BRANCH", "L6-7-1"));

        SimTaskResponseMessage terminal = orchestrator.handleRequest(
                n1Request(sha, size, acContingencies(100.0, contingencies)));

        verify(modelLoader, never()).load(any(), any());
        assertThat(published).hasSize(2);
        assertThat(published.get(0).status()).isEqualTo(SimulationTaskStatus.RUNNING);
        assertThat(published.get(1).status()).isEqualTo(SimulationTaskStatus.FAILED);
        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.FAILED);
        assertThat(terminal.result()).isNull();
        assertThat(terminal.error()).isNotNull();
        assertThat(terminal.error().code()).isEqualTo("SIM-501-001");
        assertThat(terminal.error().retryable()).isFalse();
        assertThat(Files.exists(storageRoot.resolve("simulation/results/" + TASK_ID + "/result.json")))
                .isFalse();
        assertThat(orchestrator.getStatus(TASK_ID).orElseThrow().error().code())
                .isEqualTo("SIM-501-001");
    }

    // --- Slice 3A: SLD/NAD diagram generation through the orchestrator (PBI-10) ---

    private static LoadFlowRequestParameters diagramParams(String mode, String diagramType) {
        return new LoadFlowRequestParameters(mode, 1e-6, 30, 1.0, null,
                new VoltageLimitsDto(0.9, 1.1), 100.0, true, diagramType);
    }

    private SimulationProperties diagramProperties() {
        SimulationProperties properties = properties(2);
        properties.setDiagramEnabled(true);
        return properties;
    }

    @Test
    void generateDiagramTrueSldWritesSvgAndResultDiagram() throws Exception {
        String sha = storeIeee14Model();
        SimTaskOrchestrator orchestrator = new SimTaskOrchestrator(
                storage, new PowSyBlLoadFlowSolver(), published::add, objectMapper, diagramProperties());

        SimTaskResponseMessage terminal = orchestrator.handleRequest(
                request(sha, diagramParams("AC", "SLD")));

        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        assertThat(terminal.result()).isNotNull();
        assertThat(terminal.result().diagram()).isInstanceOf(
                SimulationContracts.DiagramReference.class);
        SimulationContracts.DiagramReference ref =
                (SimulationContracts.DiagramReference) terminal.result().diagram();
        assertThat(ref.type()).isEqualTo("SLD");
        assertThat(ref.objectKey())
                .isEqualTo("simulation/results/" + TASK_ID + "/diagram-sld.svg");
        assertThat(ref.sha256()).matches("[0-9a-f]{64}");

        Path svgFile = storageRoot.resolve(ref.objectKey());
        assertThat(Files.isRegularFile(svgFile)).isTrue();
        byte[] svgBytes = Files.readAllBytes(svgFile);
        assertThat(SharedStorageService.sha256Hex(svgBytes)).isEqualTo(ref.sha256());
        String svg = new String(svgBytes, java.nio.charset.StandardCharsets.UTF_8);
        assertThat(svg).contains("<svg");
        assertThat(svg.toLowerCase(java.util.Locale.ROOT)).doesNotContain("<script", "javascript:", "<foreignobject");

        byte[] resultBytes = Files.readAllBytes(
                storageRoot.resolve(terminal.result().resultObjectKey()));
        SimulationResult parsed = objectMapper.readValue(resultBytes, SimulationResult.class);
        assertThat(parsed.diagram()).isNotNull();
        assertThat(parsed.diagram().type()).isEqualTo("SLD");
        assertThat(parsed.diagram().objectKey()).isEqualTo(ref.objectKey());
        assertThat(parsed.diagram().sha256()).isEqualTo(ref.sha256());
    }

    @Test
    void generateDiagramTrueNadWritesNadSvg() throws Exception {
        String sha = storeIeee14Model();
        SimTaskOrchestrator orchestrator = new SimTaskOrchestrator(
                storage, new PowSyBlLoadFlowSolver(), published::add, objectMapper, diagramProperties());

        SimTaskResponseMessage terminal = orchestrator.handleRequest(
                request(sha, diagramParams("AC", "NAD")));

        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        SimulationContracts.DiagramReference ref =
                (SimulationContracts.DiagramReference) terminal.result().diagram();
        assertThat(ref.type()).isEqualTo("NAD");
        assertThat(ref.objectKey())
                .isEqualTo("simulation/results/" + TASK_ID + "/diagram-nad.svg");
        Path svgFile = storageRoot.resolve(ref.objectKey());
        assertThat(Files.isRegularFile(svgFile)).isTrue();
        assertThat(SharedStorageService.sha256Hex(Files.readAllBytes(svgFile)))
                .isEqualTo(ref.sha256());
        assertThat(Files.exists(storageRoot.resolve(
                "simulation/results/" + TASK_ID + "/diagram-sld.svg"))).isFalse();
    }

    @Test
    void generateDiagramTrueDcModeStillWritesDiagram() {
        String sha = storeIeee14Model();
        SimTaskOrchestrator orchestrator = new SimTaskOrchestrator(
                storage, new PowSyBlLoadFlowSolver(), published::add, objectMapper, diagramProperties());

        SimTaskResponseMessage terminal = orchestrator.handleRequest(
                request(sha, diagramParams("DC", "SLD")));

        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        assertThat(terminal.result().diagram()).isNotNull();
        assertThat(Files.isRegularFile(storageRoot.resolve(
                "simulation/results/" + TASK_ID + "/diagram-sld.svg"))).isTrue();
    }

    @Test
    void generateDiagramFalseLeavesDiagramNullAndWritesNoSvg() {
        String sha = storeIeee14Model();
        SimTaskOrchestrator orchestrator = new SimTaskOrchestrator(
                storage, new PowSyBlLoadFlowSolver(), published::add, objectMapper, diagramProperties());

        SimTaskResponseMessage terminal = orchestrator.handleRequest(request(sha, ac(30)));

        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        assertThat(terminal.result().diagram()).isNull();
        assertThat(Files.exists(storageRoot.resolve(
                "simulation/results/" + TASK_ID + "/diagram-sld.svg"))).isFalse();
        assertThat(Files.exists(storageRoot.resolve(
                "simulation/results/" + TASK_ID + "/diagram-nad.svg"))).isFalse();
    }

    @Test
    void diagramFeatureFlagDisabledLeavesDiagramNullAndWritesNoSvg() {
        String sha = storeIeee14Model();
        SimulationProperties disabled = properties(2);
        disabled.setDiagramEnabled(false);
        SimTaskOrchestrator orchestrator = new SimTaskOrchestrator(
                storage, new PowSyBlLoadFlowSolver(), published::add, objectMapper, disabled);

        SimTaskResponseMessage terminal = orchestrator.handleRequest(
                request(sha, diagramParams("AC", "SLD")));

        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        assertThat(terminal.result().diagram()).isNull();
        assertThat(Files.exists(storageRoot.resolve(
                "simulation/results/" + TASK_ID + "/diagram-sld.svg"))).isFalse();
    }

    @Test
    void n1SecurityAnalysisWithGenerateDiagramReusesSingleParsedNetworkAndWritesSvg() throws Exception {
        String sha = storeModel("IEEE_30");
        long size = cases.findCase("IEEE_30").orElseThrow().xiidmBytes().length;
        NetworkModelLoader modelLoader = spy(new NetworkModelLoader());
        PowSyBlLoadFlowSolver loadFlowSolver = new PowSyBlLoadFlowSolver();
        PowSyBlSecurityAnalysisSolver securityAnalysisSolver =
                new PowSyBlSecurityAnalysisSolver(loadFlowSolver);
        SimulationProperties properties = properties(2);
        properties.setN1Enabled(true);
        properties.setDiagramEnabled(true);
        SimTaskOrchestrator orchestrator = new SimTaskOrchestrator(
                storage, loadFlowSolver, published::add, objectMapper, properties,
                modelLoader, securityAnalysisSolver, new PowSyBlDiagramGenerator());
        LoadFlowRequestParameters parameters = new LoadFlowRequestParameters(
                "AC", 1e-6, 30, 1.0, null, new VoltageLimitsDto(0.9, 1.1), 100.0, true, "SLD",
                List.of(), List.of(new ContingencySpec("C-001", "BRANCH", "L6-7-1")));

        SimTaskResponseMessage terminal = orchestrator.handleRequest(
                n1Request(sha, size, parameters));

        verify(modelLoader, times(1)).load(any(), any());
        assertThat(securityAnalysisSolver.modelParseCount()).isEqualTo(1);
        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        assertThat(terminal.result().diagram()).isNotNull();
        SimulationContracts.DiagramReference ref =
                (SimulationContracts.DiagramReference) terminal.result().diagram();
        assertThat(ref.type()).isEqualTo("SLD");
        assertThat(ref.objectKey())
                .isEqualTo("simulation/results/" + TASK_ID + "/diagram-sld.svg");
        Path svgFile = storageRoot.resolve(ref.objectKey());
        assertThat(Files.isRegularFile(svgFile)).isTrue();
        assertThat(SharedStorageService.sha256Hex(Files.readAllBytes(svgFile)))
                .isEqualTo(ref.sha256());
        SimulationResult parsed = objectMapper.readValue(
                Files.readAllBytes(storageRoot.resolve(terminal.result().resultObjectKey())),
                SimulationResult.class);
        assertThat(parsed.diagram()).isNotNull();
        assertThat(parsed.diagram().sha256()).isEqualTo(ref.sha256());
    }

    // --- PBI-12 / Slice 4A: cancellation and timeout interruption (AC-12-4 / 12-7 / 12-8 / 12-10) ---

    private SimTaskRequestMessage requestFor(String taskId, String sha256, LoadFlowRequestParameters parameters) {
        int size = cases.findCase("IEEE_14").orElseThrow().xiidmBytes().length;
        ModelRef model = new ModelRef(MODEL_ID, "BUILT_IN", "XIIDM", "IEEE_14", OBJECT_KEY, sha256, size);
        return new SimTaskRequestMessage(
                "1.0",
                "aaaaaaaa-1111-4222-8333-bbbbbbbbbbbb",
                taskId,
                TENANT_ID,
                "22222222-2222-4222-8222-222222222222",
                "4bf92f3577b34da6a3ce929d0e0e4736",
                1,
                "2026-12-22T08:00:00Z",
                SimulationTaskType.LOAD_FLOW,
                model,
                parameters);
    }

    private static SimulationResult stubLoadFlowResult(String taskId, String sha256) {
        return new SimulationResult(
                "1.0",
                taskId,
                SimulationTaskType.LOAD_FLOW,
                MODEL_ID,
                sha256,
                "2026-12-22T08:00:02Z",
                new EngineMetadata("7.5.0", "open-loadflow", "3.0.2", "25"),
                new LoadFlowResultDto(LoadFlowMode.AC, true, 3,
                        new LoadFlowSummary(272.393272, 259.0, 13.393272, 14, 20),
                        List.of(), List.of()),
                null,
                List.of(),
                null);
    }

    private PowSyBlLoadFlowSolver slowSolver(String slowTaskId,
                                             long sleepMs,
                                             CountDownLatch entered,
                                             AtomicBoolean workerInterrupted) {
        PowSyBlLoadFlowSolver solver = mock(PowSyBlLoadFlowSolver.class);
        when(solver.solve(any(byte[].class), anyString(), anyString(), anyString(), any()))
                .thenAnswer(invocation -> {
                    String taskId = invocation.getArgument(1);
                    String sha = invocation.getArgument(3);
                    if (slowTaskId.equals(taskId)) {
                        if (entered != null) {
                            entered.countDown();
                        }
                        try {
                            Thread.sleep(sleepMs);
                        } catch (InterruptedException e) {
                            if (workerInterrupted != null) {
                                workerInterrupted.set(true);
                            }
                            throw e;
                        }
                    }
                    return stubLoadFlowResult(taskId, sha);
                });
        return solver;
    }

    private static void awaitRunning(SimTaskOrchestrator orchestrator, String taskId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 3_000;
        while (System.currentTimeMillis() < deadline) {
            var status = orchestrator.getStatus(taskId);
            if (status.isPresent() && status.get().status() == SimulationTaskStatus.RUNNING) {
                return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("Task did not reach RUNNING in time: " + taskId);
    }

    @Test
    void requestCancelInterruptsRunningTaskPublishesCancelledAndReleasesSlot() throws Exception {
        String sha = storeIeee14Model();
        CountDownLatch entered = new CountDownLatch(1);
        AtomicBoolean workerInterrupted = new AtomicBoolean(false);
        PowSyBlLoadFlowSolver solver = slowSolver(TASK_ID, 30_000, entered, workerInterrupted);
        SimulationProperties properties = properties(1);
        SimTaskOrchestrator orchestrator = new SimTaskOrchestrator(
                storage, solver, published::add, objectMapper, properties);
        ExecutorService testExecutor = Executors.newSingleThreadExecutor();
        try {
            Future<SimTaskResponseMessage> handleFuture = testExecutor.submit(
                    () -> orchestrator.handleRequest(requestFor(TASK_ID, sha, ac(30))));
            assertThat(entered.await(3, TimeUnit.SECONDS)).isTrue();
            awaitRunning(orchestrator, TASK_ID);

            long cancelStart = System.nanoTime();
            String state = orchestrator.requestCancel(UUID.fromString(TASK_ID));
            long cancelElapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - cancelStart);

            assertThat(state).isEqualTo("RUNNING");
            assertThat(cancelElapsedMs).isLessThan(1_000L);

            SimTaskResponseMessage terminal = handleFuture.get(2, TimeUnit.SECONDS);
            assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.CANCELLED);
            assertThat(terminal.progressPercent()).isEqualTo(100);
            assertThat(terminal.result()).isNull();
            assertThat(terminal.error()).isNull();
            assertThat(Files.exists(storageRoot.resolve(
                    "simulation/results/" + TASK_ID + "/result.json"))).isFalse();
            assertThat(published.stream().filter(m -> m.status() == SimulationTaskStatus.CANCELLED))
                    .hasSize(1);
            long interruptDeadline = System.currentTimeMillis() + 2_000;
            while (!workerInterrupted.get() && System.currentTimeMillis() < interruptDeadline) {
                Thread.sleep(10);
            }
            assertThat(workerInterrupted.get()).isTrue();

            SimulationTaskStatusView status = orchestrator.getStatus(TASK_ID).orElseThrow();
            assertThat(status.status()).isEqualTo(SimulationTaskStatus.CANCELLED);
            assertThat(status.progressPercent()).isEqualTo(100);

            String nextTaskId = "9a8b7c6d-1e2f-4a3b-8c4d-5e6f7a8b9c0d";
            SimTaskResponseMessage next = orchestrator.handleRequest(
                    requestFor(nextTaskId, sha, ac(30)));
            assertThat(next.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
            assertThat(next.error()).isNull();
        } finally {
            testExecutor.shutdownNow();
        }
    }

    @Test
    void executionTimeoutInterruptsWorkerPublishesTimeoutSim408001AndReleasesSlot() throws Exception {
        String sha = storeIeee14Model();
        CountDownLatch entered = new CountDownLatch(1);
        AtomicBoolean workerInterrupted = new AtomicBoolean(false);
        PowSyBlLoadFlowSolver solver = slowSolver(TASK_ID, 30_000, entered, workerInterrupted);
        SimulationProperties properties = properties(1);
        properties.setTimeoutEnabled(true);
        properties.setTaskTimeoutSeconds(1);
        SimTaskOrchestrator orchestrator = new SimTaskOrchestrator(
                storage, solver, published::add, objectMapper, properties);

        long start = System.nanoTime();
        SimTaskResponseMessage terminal = orchestrator.handleRequest(requestFor(TASK_ID, sha, ac(30)));
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertThat(entered.getCount()).isZero();
        assertThat(elapsedMs).isBetween(900L, 5_000L);
        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.TIMEOUT);
        assertThat(terminal.progressPercent()).isEqualTo(100);
        assertThat(terminal.result()).isNull();
        assertThat(terminal.error()).isNotNull();
        assertThat(terminal.error().code()).isEqualTo("SIM-408-001");
        assertThat(terminal.error().reason()).isEqualTo("TIMEOUT");
        assertThat(terminal.error().retryable()).isFalse();
        assertThat(Files.exists(storageRoot.resolve(
                "simulation/results/" + TASK_ID + "/result.json"))).isFalse();
        assertThat(published.stream().filter(m -> m.status() == SimulationTaskStatus.TIMEOUT))
                .hasSize(1);
        assertThat(orchestrator.getStatus(TASK_ID).orElseThrow().status())
                .isEqualTo(SimulationTaskStatus.TIMEOUT);
        assertThat(orchestrator.getStatus(TASK_ID).orElseThrow().error().code())
                .isEqualTo("SIM-408-001");

        long deadline = System.currentTimeMillis() + 2_000;
        while (!workerInterrupted.get() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
        assertThat(workerInterrupted.get()).isTrue();

        String nextTaskId = "8b7a6c5d-0e1f-4a2b-9c3d-4e5f6a7b8c9d";
        SimTaskResponseMessage next = orchestrator.handleRequest(requestFor(nextTaskId, sha, ac(30)));
        assertThat(next.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
    }

    @Test
    void timeoutDisabledDoesNotInterruptSlowTask() {
        String sha = storeIeee14Model();
        CountDownLatch entered = new CountDownLatch(1);
        AtomicBoolean workerInterrupted = new AtomicBoolean(false);
        PowSyBlLoadFlowSolver solver = slowSolver(TASK_ID, 1_200, entered, workerInterrupted);
        SimulationProperties properties = properties(1);
        properties.setTimeoutEnabled(false);
        properties.setTaskTimeoutSeconds(1);
        SimTaskOrchestrator orchestrator = new SimTaskOrchestrator(
                storage, solver, published::add, objectMapper, properties);

        long start = System.nanoTime();
        SimTaskResponseMessage terminal = orchestrator.handleRequest(requestFor(TASK_ID, sha, ac(30)));
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertThat(elapsedMs).isGreaterThanOrEqualTo(1_100L);
        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        assertThat(terminal.error()).isNull();
        assertThat(workerInterrupted.get()).isFalse();
        assertThat(published.stream().filter(m -> m.status() == SimulationTaskStatus.TIMEOUT))
                .isEmpty();
        assertThat(Files.isRegularFile(storageRoot.resolve(
                "simulation/results/" + TASK_ID + "/result.json"))).isTrue();
    }

    @Test
    void requestCancelForUnknownTaskReturnsUnknownAndRegistersTombstone() {
        String sha = storeIeee14Model();
        SimTaskOrchestrator orchestrator = new SimTaskOrchestrator(
                storage, mock(PowSyBlLoadFlowSolver.class), published::add, objectMapper, properties(1));
        String cancelledBeforeStartId = "6a5b4c3d-2e1f-4a9b-8c7d-6e5f4a3b2c1d";

        String state = orchestrator.requestCancel(cancelledBeforeStartId);
        assertThat(state).isEqualTo("UNKNOWN");

        SimTaskResponseMessage terminal = orchestrator.handleRequest(
                requestFor(cancelledBeforeStartId, sha, ac(30)));
        assertThat(terminal.status()).isEqualTo(SimulationTaskStatus.CANCELLED);
        assertThat(terminal.progressPercent()).isEqualTo(100);
        assertThat(terminal.result()).isNull();
        assertThat(terminal.error()).isNull();
        assertThat(Files.exists(storageRoot.resolve(
                "simulation/results/" + cancelledBeforeStartId + "/result.json"))).isFalse();
        assertThat(published).hasSize(1);
        assertThat(published.get(0).status()).isEqualTo(SimulationTaskStatus.CANCELLED);
    }
}
