package com.sconnect.simulation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.powsybl.iidm.network.Network;
import com.sconnect.simulation.config.SimulationProperties;
import com.sconnect.simulation.model.SimulationContracts;
import com.sconnect.simulation.model.SimulationContracts.DiagramReference;
import com.sconnect.simulation.model.SimulationContracts.EngineMetadata;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowRequestParameters;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowResultDto;
import com.sconnect.simulation.model.SimulationContracts.ModelRef;
import com.sconnect.simulation.model.SimulationContracts.SecurityAnalysisResult;
import com.sconnect.simulation.model.SimulationContracts.SecurityAnalysisSummary;
import com.sconnect.simulation.model.SimulationContracts.SimTaskRequestMessage;
import com.sconnect.simulation.model.SimulationContracts.SimTaskResponseMessage;
import com.sconnect.simulation.model.SimulationContracts.SimulationErrorPayload;
import com.sconnect.simulation.model.SimulationContracts.SimulationResult;
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskStatus;
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskStatusView;
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskType;
import com.sconnect.simulation.model.SimulationContracts.TaskResultReference;
import com.sconnect.simulation.model.SimulationContracts.TaskResultSummary;
import com.sconnect.simulation.model.SimulationException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;

/**
 * Task orchestrator: idempotent per taskId, bounded concurrency, RUNNING(10) -> terminal(100) events,
 * in-memory status view for core reconciliation.
 */
@Service
public class SimTaskOrchestrator {

    public static final int MAX_MODEL_BYTES = 20 * 1024 * 1024;
    public static final int RUNNING_PROGRESS = 10;
    public static final int TERMINAL_PROGRESS = 100;
    public static final String SOURCE_TYPE_UPLOAD = "UPLOAD";

    private final SharedStorageService storage;
    private final PowSyBlLoadFlowSolver solver;
    private final PowSyBlSecurityAnalysisSolver securityAnalysisSolver;
    private final PowSyBlDiagramGenerator diagramGenerator;
    private final NetworkModelLoader modelLoader;
    private final TaskResponsePublisher publisher;
    private final ObjectMapper objectMapper;
    private final SimulationProperties properties;
    private final Semaphore permits;

    private final ConcurrentHashMap<String, SimulationTaskStatusView> views = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, SimTaskResponseMessage> terminalMessages = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Object> taskLocks = new ConcurrentHashMap<>();

    @Autowired
    public SimTaskOrchestrator(SharedStorageService storage,
                               PowSyBlLoadFlowSolver solver,
                               ObjectProvider<TaskResponsePublisher> publisherProvider,
                               ObjectMapper objectMapper,
                               SimulationProperties properties,
                               NetworkModelLoader modelLoader,
                               PowSyBlSecurityAnalysisSolver securityAnalysisSolver,
                               PowSyBlDiagramGenerator diagramGenerator) {
        this(storage, solver, publisherProvider.getIfAvailable(() -> message -> { }), objectMapper,
                properties, modelLoader, securityAnalysisSolver, diagramGenerator);
    }

    /**
     * Compatibility constructor for Sprint 1 callers/tests: wires the stateless XIIDM/IEEE_CDF/MATPOWER loader.
     */
    public SimTaskOrchestrator(SharedStorageService storage,
                               PowSyBlLoadFlowSolver solver,
                               TaskResponsePublisher publisher,
                               ObjectMapper objectMapper,
                               SimulationProperties properties) {
        this(storage, solver, publisher, objectMapper, properties, new NetworkModelLoader());
    }

    public SimTaskOrchestrator(SharedStorageService storage,
                               PowSyBlLoadFlowSolver solver,
                               TaskResponsePublisher publisher,
                               ObjectMapper objectMapper,
                               SimulationProperties properties,
                               NetworkModelLoader modelLoader) {
        this(storage, solver, publisher, objectMapper, properties, modelLoader,
                new PowSyBlSecurityAnalysisSolver(solver));
    }

    public SimTaskOrchestrator(SharedStorageService storage,
                               PowSyBlLoadFlowSolver solver,
                               TaskResponsePublisher publisher,
                               ObjectMapper objectMapper,
                               SimulationProperties properties,
                               NetworkModelLoader modelLoader,
                               PowSyBlSecurityAnalysisSolver securityAnalysisSolver) {
        this(storage, solver, publisher, objectMapper, properties, modelLoader, securityAnalysisSolver,
                new PowSyBlDiagramGenerator());
    }

    public SimTaskOrchestrator(SharedStorageService storage,
                               PowSyBlLoadFlowSolver solver,
                               TaskResponsePublisher publisher,
                               ObjectMapper objectMapper,
                               SimulationProperties properties,
                               NetworkModelLoader modelLoader,
                               PowSyBlSecurityAnalysisSolver securityAnalysisSolver,
                               PowSyBlDiagramGenerator diagramGenerator) {
        this.storage = storage;
        this.solver = solver;
        this.securityAnalysisSolver = securityAnalysisSolver == null
                ? new PowSyBlSecurityAnalysisSolver(solver)
                : securityAnalysisSolver;
        this.diagramGenerator = diagramGenerator == null ? new PowSyBlDiagramGenerator() : diagramGenerator;
        this.modelLoader = modelLoader;
        this.publisher = publisher;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.permits = new Semaphore(Math.max(1, properties.getMaxConcurrent()));
    }

    /**
     * Handles one sim.task.req delivery. A repeated taskId that already reached a terminal state
     * replays the cached terminal event without re-solving or re-writing the result file (contract §6.9).
     */
    public SimTaskResponseMessage handleRequest(SimTaskRequestMessage request) {
        validateRequest(request);
        String taskId = request.taskId();
        Object lock = taskLocks.computeIfAbsent(taskId, key -> new Object());
        synchronized (lock) {
            SimTaskResponseMessage cached = terminalMessages.get(taskId);
            if (cached != null) {
                publisher.publish(cached);
                return cached;
            }
            boolean acquired = false;
            try {
                permits.acquire();
                acquired = true;
                cached = terminalMessages.get(taskId);
                if (cached != null) {
                    publisher.publish(cached);
                    return cached;
                }
                return execute(request);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return finishFailed(request, Instant.now(), new SimulationException(
                        "SIM-500-001", "Task execution was interrupted", true, "INTERNAL_ERROR", Map.of()));
            } finally {
                if (acquired) {
                    permits.release();
                }
            }
        }
    }

    public Optional<SimulationTaskStatusView> getStatus(String taskId) {
        return Optional.ofNullable(views.get(taskId));
    }

    private void validateRequest(SimTaskRequestMessage request) {
        if (request == null || request.taskId() == null || request.taskId().isBlank()) {
            throw new SimulationException("SIM-400-001", "taskId is required", false, "INVALID_MODEL",
                    Map.of("field", "taskId"));
        }
        if (!SimulationContracts.SCHEMA_VERSION.equals(request.schemaVersion())) {
            throw new SimulationException("SIM-400-001", "Unsupported schemaVersion", false, "INVALID_MODEL",
                    Map.of("field", "schemaVersion"));
        }
        if (request.model() == null || request.parameters() == null) {
            throw new SimulationException("SIM-400-001", "model and parameters are required", false, "INVALID_MODEL",
                    Map.of("field", request.model() == null ? "model" : "parameters"));
        }
    }

    private SimTaskResponseMessage execute(SimTaskRequestMessage request) {
        Instant started = Instant.now();
        String startedAt = timestamp(started);
        String taskId = request.taskId();
        SimTaskResponseMessage running = buildMessage(request,
                SimulationTaskStatus.RUNNING,
                RUNNING_PROGRESS,
                startedAt,
                null,
                null,
                null,
                null);
        views.put(taskId, new SimulationTaskStatusView(taskId, SimulationTaskStatus.RUNNING, RUNNING_PROGRESS, startedAt, null));
        publisher.publish(running);
        try {
            SimulationTaskType taskType = request.taskType();
            if (taskType != SimulationTaskType.LOAD_FLOW
                    && taskType != SimulationTaskType.N1_SECURITY_ANALYSIS) {
                throw new SimulationException("SIM-501-001",
                        "Task type is not available in this release",
                        false,
                        "INTERNAL_ERROR",
                        Map.of("taskType", String.valueOf(taskType)));
            }
            if (taskType == SimulationTaskType.N1_SECURITY_ANALYSIS && !properties.isN1Enabled()) {
                throw new SimulationException("SIM-501-001",
                        "N-1 security analysis is not available in this release",
                        false,
                        "INTERNAL_ERROR",
                        Map.of("taskType", taskType.name(), "field", "n1Enabled"));
            }
            ModelRef model = request.model();
            if (model.sizeBytes() > MAX_MODEL_BYTES) {
                throw new SimulationException("SIM-400-004",
                        "Model file exceeds the 20 MB limit",
                        false,
                        "INVALID_MODEL",
                        Map.of("sizeBytes", model.sizeBytes()));
            }
            LoadFlowRequestParameters parameters = request.parameters();
            SolveOutcome outcome;
            if (taskType == SimulationTaskType.N1_SECURITY_ANALYSIS) {
                outcome = solveSecurityAnalysis(model, taskId, parameters);
            } else if (SOURCE_TYPE_UPLOAD.equals(model.sourceType())) {
                outcome = solveUploadModel(model, taskId, parameters);
            } else {
                byte[] modelBytes = storage.read(model.objectKey(), model.sha256());
                if (modelBytes.length > MAX_MODEL_BYTES) {
                    throw new SimulationException("SIM-400-004",
                            "Model file exceeds the 20 MB limit",
                            false,
                            "INVALID_MODEL",
                            Map.of("sizeBytes", modelBytes.length));
                }
                if (shouldGenerateDiagram(parameters)) {
                    String format = model.format() == null || model.format().isBlank()
                            ? NetworkModelLoader.FORMAT_XIIDM
                            : model.format();
                    Network network = modelLoader.load(format, modelBytes);
                    SimulationResult solved = solver.solve(network, taskId, model.modelId(), model.sha256(), parameters);
                    outcome = new SolveOutcome(solved, network);
                } else {
                    SimulationResult solved = solver.solve(modelBytes, taskId, model.modelId(), model.sha256(), parameters);
                    outcome = new SolveOutcome(solved, null);
                }
            }
            SimulationResult result = outcome.result();
            if (shouldGenerateDiagram(parameters)) {
                result = attachDiagram(taskId, parameters, result, outcome.network());
            }
            byte[] resultJson = objectMapper.writeValueAsBytes(result);
            SharedStorageService.ResultWrite written = storage.writeResult(taskId, resultJson);
            TaskResultSummary summary = buildTaskResultSummary(result);
            Instant finished = Instant.now();
            TaskResultReference reference = new TaskResultReference(
                    written.objectKey(), written.sha256(), result.diagram(), summary);
            SimTaskResponseMessage succeeded = buildMessage(request,
                    SimulationTaskStatus.SUCCEEDED,
                    TERMINAL_PROGRESS,
                    startedAt,
                    timestamp(finished),
                    durationMs(started, finished),
                    reference,
                    null);
            rememberTerminal(succeeded);
            publisher.publish(succeeded);
            return succeeded;
        } catch (SimulationException e) {
            return finishFailed(request, started, e);
        } catch (Exception e) {
            return finishFailed(request, started, new SimulationException(
                    "SIM-500-001", "Unexpected internal error during simulation", true, "INTERNAL_ERROR", Map.of()));
        }
    }

    private static TaskResultSummary buildTaskResultSummary(SimulationResult result) {
        LoadFlowResultDto loadFlow = result.loadFlow();
        int violationCount = result.violations() == null ? 0 : result.violations().size();
        SecurityAnalysisResult securityAnalysis = result.securityAnalysis();
        if (securityAnalysis != null) {
            SecurityAnalysisSummary summary = securityAnalysis.summary();
            return new TaskResultSummary(
                    securityAnalysis.baseCase().converged(),
                    securityAnalysis.baseCase().iterationCount(),
                    loadFlow.summary().totalGenerationMw(),
                    loadFlow.summary().totalLoadMw(),
                    loadFlow.summary().totalLossMw(),
                    loadFlow.summary().busCount(),
                    loadFlow.summary().branchCount(),
                    violationCount,
                    summary.contingencyCount(),
                    summary.nonConvergedCount() + summary.islandedCount());
        }
        return new TaskResultSummary(
                loadFlow.converged(),
                loadFlow.iterationCount(),
                loadFlow.summary().totalGenerationMw(),
                loadFlow.summary().totalLoadMw(),
                loadFlow.summary().totalLossMw(),
                loadFlow.summary().busCount(),
                loadFlow.summary().branchCount(),
                violationCount,
                0,
                0);
    }

    /**
     * N-1 path: reads the model bytes once, parses once through the injected loader and
     * delegates the full contingency scan to the security analysis solver (AC-09-8).
     */
    private SolveOutcome solveSecurityAnalysis(ModelRef model,
                                               String taskId,
                                               LoadFlowRequestParameters parameters) {
        byte[] modelBytes = readSecurityAnalysisModelBytes(model);
        Network network = modelLoader.load(model.format(), modelBytes);
        securityAnalysisSolver.recordModelParse();
        SimulationResult solved = securityAnalysisSolver.solve(network, taskId, model.modelId(), model.sha256(), parameters);
        return new SolveOutcome(solved, network);
    }

    private byte[] readSecurityAnalysisModelBytes(ModelRef model) {
        if (SOURCE_TYPE_UPLOAD.equals(model.sourceType())) {
            if (model.objectKey() == null || model.objectKey().isBlank()) {
                throw invalidUploadRef("objectKey");
            }
            if (model.sha256() == null || model.sha256().isBlank()) {
                throw invalidUploadRef("sha256");
            }
            byte[] modelBytes = storage.read(model.objectKey(), null);
            if (modelBytes.length > MAX_MODEL_BYTES) {
                throw new SimulationException("SIM-400-004",
                        "Model file exceeds the 20 MB limit",
                        false,
                        "INVALID_MODEL",
                        Map.of("sizeBytes", modelBytes.length));
            }
            String actualSha256 = SharedStorageService.sha256Hex(modelBytes);
            if (!actualSha256.equalsIgnoreCase(model.sha256().trim())) {
                throw new SimulationException("SIM-400-003",
                        "Model file SHA-256 mismatch",
                        false,
                        "INVALID_MODEL",
                        Map.of("objectKey", model.objectKey()));
            }
            return modelBytes;
        }
        byte[] modelBytes = storage.read(model.objectKey(), model.sha256());
        if (modelBytes.length > MAX_MODEL_BYTES) {
            throw new SimulationException("SIM-400-004",
                    "Model file exceeds the 20 MB limit",
                    false,
                    "INVALID_MODEL",
                    Map.of("sizeBytes", modelBytes.length));
        }
        return modelBytes;
    }

    private SolveOutcome solveUploadModel(ModelRef model,
                                          String taskId,
                                          LoadFlowRequestParameters parameters) {
        if (model.objectKey() == null || model.objectKey().isBlank()) {
            throw invalidUploadRef("objectKey");
        }
        if (model.sha256() == null || model.sha256().isBlank()) {
            throw invalidUploadRef("sha256");
        }
        byte[] modelBytes = storage.read(model.objectKey(), null);
        if (modelBytes.length > MAX_MODEL_BYTES) {
            throw new SimulationException("SIM-400-004",
                    "Model file exceeds the 20 MB limit",
                    false,
                    "INVALID_MODEL",
                    Map.of("sizeBytes", modelBytes.length));
        }
        // UPLOAD models always recompute the digest from the stored bytes server-side (contract §8.1, AC-07-8).
        String actualSha256 = SharedStorageService.sha256Hex(modelBytes);
        if (!actualSha256.equalsIgnoreCase(model.sha256().trim())) {
            throw new SimulationException("SIM-400-003",
                    "Model file SHA-256 mismatch",
                    false,
                    "INVALID_MODEL",
                    Map.of("objectKey", model.objectKey()));
        }
        Network network = modelLoader.load(model.format(), modelBytes);
        SimulationResult solved = solver.solve(network, taskId, model.modelId(), model.sha256(), parameters);
        return new SolveOutcome(solved, network);
    }

    private boolean shouldGenerateDiagram(LoadFlowRequestParameters parameters) {
        return parameters != null
                && Boolean.TRUE.equals(parameters.generateDiagram())
                && properties.isDiagramEnabled();
    }

    /**
     * Generates and validates the SVG on the already solved {@link Network}, stores it atomically
     * and returns a copy of the result carrying the frozen {@link DiagramReference}.
     */
    private SimulationResult attachDiagram(String taskId,
                                           LoadFlowRequestParameters parameters,
                                           SimulationResult result,
                                           Network network) {
        if (network == null) {
            throw new SimulationException("SIM-500-001",
                    "Diagram generation failed",
                    true,
                    "INTERNAL_ERROR",
                    Map.of("field", "network"));
        }
        String diagramType = PowSyBlDiagramGenerator.normalizeDiagramType(parameters.diagramType());
        byte[] svgBytes = diagramGenerator.generate(network, diagramType);
        UUID taskUuid;
        try {
            taskUuid = UUID.fromString(taskId);
        } catch (IllegalArgumentException e) {
            throw new SimulationException("SIM-400-001",
                    "taskId must be a valid UUID for diagram storage",
                    false,
                    "INVALID_MODEL",
                    Map.of("field", "taskId"));
        }
        DiagramReference reference = storage.writeDiagram(taskUuid, diagramType, svgBytes);
        return new SimulationResult(
                result.schemaVersion(),
                result.taskId(),
                result.taskType(),
                result.modelId(),
                result.modelSha256(),
                result.generatedAt(),
                result.engine(),
                result.loadFlow(),
                result.securityAnalysis(),
                result.violations(),
                reference);
    }

    private record SolveOutcome(SimulationResult result, Network network) {
    }

    private static SimulationException invalidUploadRef(String field) {
        return new SimulationException("SIM-400-003",
                "UPLOAD model reference is incomplete: " + field + " is required",
                false,
                "INVALID_MODEL",
                Map.of("field", field));
    }

    private SimTaskResponseMessage finishFailed(SimTaskRequestMessage request, Instant started, SimulationException error) {
        Instant finished = Instant.now();
        String finishedAt = timestamp(finished);
        SimTaskResponseMessage failed = buildMessage(request,
                SimulationTaskStatus.FAILED,
                TERMINAL_PROGRESS,
                timestamp(started),
                finishedAt,
                durationMs(started, finished),
                null,
                error.toPayload());
        rememberTerminal(failed);
        publisher.publish(failed);
        return failed;
    }

    private void rememberTerminal(SimTaskResponseMessage message) {
        terminalMessages.put(message.taskId(), message);
        views.put(message.taskId(), new SimulationTaskStatusView(
                message.taskId(),
                message.status(),
                message.progressPercent(),
                message.finishedAt(),
                message.error()));
    }

    private SimTaskResponseMessage buildMessage(SimTaskRequestMessage request,
                                                SimulationTaskStatus status,
                                                int progressPercent,
                                                String startedAt,
                                                String finishedAt,
                                                Long durationMs,
                                                TaskResultReference result,
                                                SimulationErrorPayload error) {
        return new SimTaskResponseMessage(
                SimulationContracts.SCHEMA_VERSION,
                UUID.randomUUID().toString(),
                request.taskId(),
                request.tenantId(),
                request.traceId(),
                request.attempt(),
                status,
                progressPercent,
                timestamp(Instant.now()),
                startedAt,
                finishedAt,
                durationMs,
                engine(),
                result,
                error);
    }

    private static EngineMetadata engine() {
        return PowSyBlLoadFlowSolver.engineMetadata();
    }

    private static String timestamp(Instant instant) {
        return instant.truncatedTo(ChronoUnit.SECONDS).toString();
    }

    private static long durationMs(Instant started, Instant finished) {
        return Math.max(0L, Duration.between(started, finished).toMillis());
    }
}
