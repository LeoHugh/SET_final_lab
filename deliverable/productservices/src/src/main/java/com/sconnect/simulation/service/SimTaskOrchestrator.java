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
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Task orchestrator: idempotent per taskId, bounded concurrency, RUNNING(10) -> terminal(100) events,
 * in-memory status view for core reconciliation, cancellation (AC-12-4) and execution timeout
 * interruption (AC-12-7/12-8).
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
    private final ThreadPoolExecutor workers;
    private final AtomicInteger workerSeq = new AtomicInteger(1);

    private final SimTaskStateStore stateStore;
    private final String nodeId = UUID.randomUUID().toString();
    private final ConcurrentHashMap<String, Object> taskLocks = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, RunningTaskHandle> runningTasks = new ConcurrentHashMap<>();
    private final Set<UUID> cancelledTaskIds = ConcurrentHashMap.newKeySet();

    @Autowired
    public SimTaskOrchestrator(SharedStorageService storage,
                               PowSyBlLoadFlowSolver solver,
                               ObjectProvider<TaskResponsePublisher> publisherProvider,
                               ObjectMapper objectMapper,
                               SimulationProperties properties,
                               NetworkModelLoader modelLoader,
                               PowSyBlSecurityAnalysisSolver securityAnalysisSolver,
                               PowSyBlDiagramGenerator diagramGenerator,
                               ObjectProvider<MeterRegistry> meterRegistryProvider) {
        this(storage, solver, publisherProvider.getIfAvailable(() -> message -> { }), objectMapper,
                properties, modelLoader, securityAnalysisSolver, diagramGenerator,
                meterRegistryProvider == null ? null : meterRegistryProvider.getIfAvailable());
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
        this(storage, solver, publisher, objectMapper, properties, modelLoader,
                securityAnalysisSolver, diagramGenerator, null);
    }

    public SimTaskOrchestrator(SharedStorageService storage,
                               PowSyBlLoadFlowSolver solver,
                               TaskResponsePublisher publisher,
                               ObjectMapper objectMapper,
                               SimulationProperties properties,
                               NetworkModelLoader modelLoader,
                               PowSyBlSecurityAnalysisSolver securityAnalysisSolver,
                               PowSyBlDiagramGenerator diagramGenerator,
                               MeterRegistry meterRegistry) {
        this(storage, solver, publisher, objectMapper, properties, modelLoader,
                securityAnalysisSolver, diagramGenerator, meterRegistry, null);
    }

    public SimTaskOrchestrator(SharedStorageService storage,
                               PowSyBlLoadFlowSolver solver,
                               TaskResponsePublisher publisher,
                               ObjectMapper objectMapper,
                               SimulationProperties properties,
                               NetworkModelLoader modelLoader,
                               PowSyBlSecurityAnalysisSolver securityAnalysisSolver,
                               PowSyBlDiagramGenerator diagramGenerator,
                               MeterRegistry meterRegistry,
                               SimTaskStateStore stateStore) {
        this.stateStore = stateStore != null ? stateStore
                : SimTaskStateStore.fromEnvironment(objectMapper, properties);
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
        int maxConcurrent = Math.max(1, properties.getMaxConcurrent());
        int queueCapacity = Math.max(1, properties.getQueueCapacity());
        this.workers = new ThreadPoolExecutor(
                maxConcurrent,
                maxConcurrent,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(queueCapacity),
                runnable -> {
                    Thread thread = new Thread(runnable, "sim-worker-" + workerSeq.getAndIncrement());
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
        if (meterRegistry != null) {
            Gauge.builder("executor.active.threads", this, SimTaskOrchestrator::getActiveThreads)
                    .description("Active simulation solver worker threads")
                    .tag("name", "simulation-solver")
                    .register(meterRegistry);
            Gauge.builder("executor.queued.tasks", this, SimTaskOrchestrator::getQueuedTasks)
                    .description("Queued simulation tasks awaiting a solver worker")
                    .tag("name", "simulation-solver")
                    .register(meterRegistry);
        }
    }

    public int getActiveThreads() {
        return workers.getActiveCount();
    }

    public int getQueuedTasks() {
        return workers.getQueue().size();
    }

    @PreDestroy
    public void shutdown() {
        workers.shutdownNow();
        stateStore.close();
    }

    /**
     * Handles one sim.task.req delivery. A repeated taskId that already reached a terminal state
     * replays the cached terminal event without re-solving or re-writing the result file (contract §6.9).
     */
    public SimTaskResponseMessage handleRequest(SimTaskRequestMessage request) {
        validateRequest(request);
        String taskId = request.taskId();
        UUID taskKey = taskKey(taskId);
        Object lock = taskLocks.computeIfAbsent(taskId, key -> new Object());
        synchronized (lock) {
            SimTaskResponseMessage cached = stateStore.getTerminal(taskId);
            if (cached != null) {
                publisher.publish(cached);
                return cached;
            }
            boolean cancelConsumed = stateStore.consumeCancelled(taskId);
            boolean localCancel = cancelledTaskIds.remove(taskKey);
            if (cancelConsumed || localCancel) {
                return publishCancelledBeforeStart(request);
            }
            String claimToken = nodeId + ":" + UUID.randomUUID();
            if (!stateStore.tryClaim(taskId, claimToken, claimTtlSeconds())) {
                SimTaskResponseMessage other = awaitConcurrentTerminal(taskId);
                if (other != null) {
                    publisher.publish(other);
                    return other;
                }
                throw new RetryableTaskException(
                        "Simulation task " + taskId + " is already executing on another instance");
            }
            try {
                SimTaskResponseMessage afterClaim = stateStore.getTerminal(taskId);
                if (afterClaim != null) {
                    publisher.publish(afterClaim);
                    return afterClaim;
                }
                return execute(request, taskKey);
            } finally {
                stateStore.releaseClaim(taskId, claimToken);
            }
        }
    }

    private int claimTtlSeconds() {
        int base = properties == null ? 60 : properties.getTaskTimeoutSeconds();
        return Math.max(SimTaskStateStore.MIN_CLAIM_TTL_SECONDS, base + 60);
    }

    /**
     * A duplicate delivery racing another replica's in-flight execution waits briefly for the
     * authoritative terminal message; otherwise the caller gets a retryable failure (no ack).
     */
    private SimTaskResponseMessage awaitConcurrentTerminal(String taskId) {
        long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
        while (System.nanoTime() < deadline) {
            SimTaskResponseMessage terminal = stateStore.getTerminal(taskId);
            if (terminal != null) {
                return terminal;
            }
            try {
                Thread.sleep(100L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return stateStore.getTerminal(taskId);
    }

    /**
     * AC-12-4: registers a cancellation request. Returns {@code RUNNING} when a live worker was
     * interrupted, otherwise {@code UNKNOWN} (tombstone registered for a task not yet executing).
     */
    public String requestCancel(String taskId) {
        if (taskId == null || taskId.isBlank()) {
            return "UNKNOWN";
        }
        stateStore.markCancelled(taskId);
        return cancelWithKey(taskKey(taskId));
    }

    public String requestCancel(UUID taskId) {
        if (taskId == null) {
            return "UNKNOWN";
        }
        stateStore.markCancelled(taskId.toString());
        return cancelWithKey(taskId);
    }

    private String cancelWithKey(UUID taskId) {
        cancelledTaskIds.add(taskId);
        RunningTaskHandle handle = runningTasks.get(taskId);
        if (handle == null) {
            return "UNKNOWN";
        }
        TaskContext context = handle.context();
        synchronized (context.lock) {
            if (context.terminalPublished) {
                SimTaskResponseMessage existing = context.terminalMessage;
                if (existing != null && existing.status() == SimulationTaskStatus.CANCELLED) {
                    return "RUNNING";
                }
                return "UNKNOWN";
            }
            Instant finished = Instant.now();
            SimTaskResponseMessage cancelled = buildMessage(context.request,
                    SimulationTaskStatus.CANCELLED,
                    TERMINAL_PROGRESS,
                    context.startedAt,
                    timestamp(finished),
                    durationMs(context.started, finished),
                    null,
                    null);
            publishTerminalLocked(context, cancelled);
            FutureTask<SimulationResult> future = context.future;
            if (future != null) {
                future.cancel(true);
            }
            return "RUNNING";
        }
    }

    public Optional<SimulationTaskStatusView> getStatus(String taskId) {
        return Optional.ofNullable(stateStore.getView(taskId));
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

    private SimTaskResponseMessage execute(SimTaskRequestMessage request, UUID taskKey) {
        Instant started = Instant.now();
        String startedAt = timestamp(started);
        String taskId = request.taskId();
        TaskContext context = new TaskContext(request, taskId, taskKey, started, startedAt);
        FutureTask<SimulationResult> futureTask = new FutureTask<>(() -> computeResult(context));
        context.future = futureTask;
        RunningTaskHandle handle = new RunningTaskHandle(context);
        runningTasks.put(taskKey, handle);
        SimTaskResponseMessage running = buildMessage(request,
                SimulationTaskStatus.RUNNING,
                RUNNING_PROGRESS,
                startedAt,
                null,
                null,
                null,
                null);
        stateStore.putView(new SimulationTaskStatusView(taskId, SimulationTaskStatus.RUNNING, RUNNING_PROGRESS, startedAt, null));
        try {
            workers.execute(futureTask);
        } catch (RejectedExecutionException rejected) {
            runningTasks.remove(taskKey, handle);
            if (properties.isRateLimitEnabled()) {
                return finishFailed(context, new SimulationException(
                        "SIM-429-001",
                        "Simulation worker queue is full, please retry later",
                        true,
                        "QUEUE_FULL",
                        Map.of("maxConcurrent", properties.getMaxConcurrent(),
                                "queueCapacity", properties.getQueueCapacity())));
            }
            // When rate-limit flag is disabled (overlay testing), execute on caller thread rather than injecting 429
            futureTask.run();
        }
        publisher.publish(running);
        try {
            SimulationResult result;
            if (properties.isTimeoutEnabled()) {
                result = futureTask.get(properties.getTaskTimeoutSeconds(), TimeUnit.SECONDS);
            } else {
                result = futureTask.get();
            }
            return finishSucceeded(context, result);
        } catch (TimeoutException e) {
            return finishTimeout(context);
        } catch (CancellationException e) {
            SimTaskResponseMessage terminal = context.terminalMessage;
            return terminal != null ? terminal : finishCancelled(context);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            futureTask.cancel(true);
            return finishFailed(context, new SimulationException(
                    "SIM-500-001", "Task execution was interrupted", true, "INTERNAL_ERROR", Map.of()));
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof SimulationException simulationException) {
                return finishFailed(context, simulationException);
            }
            if (cause instanceof CancellationException) {
                SimTaskResponseMessage terminal = context.terminalMessage;
                return terminal != null ? terminal : finishCancelled(context);
            }
            return finishFailed(context, new SimulationException(
                    "SIM-500-001", "Unexpected internal error during simulation", true, "INTERNAL_ERROR", Map.of()));
        } finally {
            runningTasks.remove(taskKey, handle);
        }
    }

    private SimulationResult computeResult(TaskContext context) {
        if (Thread.currentThread().isInterrupted() || cancelledTaskIds.contains(context.taskKey)
                || stateStore.isCancelled(context.taskId)) {
            throw new CancellationException("Task was cancelled before execution");
        }
        SimTaskRequestMessage request = context.request;
        String taskId = context.taskId;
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
        if (Thread.currentThread().isInterrupted() || cancelledTaskIds.contains(context.taskKey)
                || stateStore.isCancelled(context.taskId)) {
            throw new CancellationException("Task was cancelled during execution");
        }
        return result;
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

    private record RunningTaskHandle(TaskContext context) {
    }

    private static final class TaskContext {
        private final SimTaskRequestMessage request;
        private final String taskId;
        private final UUID taskKey;
        private final Instant started;
        private final String startedAt;
        private final Object lock = new Object();
        private volatile FutureTask<SimulationResult> future;
        private volatile boolean terminalPublished;
        private volatile SimTaskResponseMessage terminalMessage;

        private TaskContext(SimTaskRequestMessage request,
                            String taskId,
                            UUID taskKey,
                            Instant started,
                            String startedAt) {
            this.request = request;
            this.taskId = taskId;
            this.taskKey = taskKey;
            this.started = started;
            this.startedAt = startedAt;
        }
    }

    private static SimulationException invalidUploadRef(String field) {
        return new SimulationException("SIM-400-003",
                "UPLOAD model reference is incomplete: " + field + " is required",
                false,
                "INVALID_MODEL",
                Map.of("field", field));
    }

    private SimTaskResponseMessage finishSucceeded(TaskContext context, SimulationResult result) {
        synchronized (context.lock) {
            if (context.terminalPublished) {
                return context.terminalMessage;
            }
            try {
                byte[] resultJson = objectMapper.writeValueAsBytes(result);
                SharedStorageService.ResultWrite written = storage.writeResult(context.taskId, resultJson);
                TaskResultSummary summary = buildTaskResultSummary(result);
                Instant finished = Instant.now();
                TaskResultReference reference = new TaskResultReference(
                        written.objectKey(), written.sha256(), result.diagram(), summary);
                SimTaskResponseMessage succeeded = buildMessage(context.request,
                        SimulationTaskStatus.SUCCEEDED,
                        TERMINAL_PROGRESS,
                        context.startedAt,
                        timestamp(finished),
                        durationMs(context.started, finished),
                        reference,
                        null);
                return publishTerminalLocked(context, succeeded);
            } catch (Exception e) {
                SimulationException error = e instanceof SimulationException simulationException
                        ? simulationException
                        : new SimulationException("SIM-500-001",
                        "Unexpected internal error during simulation", true, "INTERNAL_ERROR", Map.of());
                return publishFailedLocked(context, error);
            }
        }
    }

    private SimTaskResponseMessage finishTimeout(TaskContext context) {
        synchronized (context.lock) {
            if (context.terminalPublished) {
                return context.terminalMessage;
            }
            FutureTask<SimulationResult> future = context.future;
            if (future != null) {
                future.cancel(true);
            }
            Instant finished = Instant.now();
            SimulationErrorPayload error = new SimulationErrorPayload(
                    "SIM-408-001",
                    "Task execution timed out",
                    false,
                    "TIMEOUT",
                    Map.of());
            SimTaskResponseMessage timeout = buildMessage(context.request,
                    SimulationTaskStatus.TIMEOUT,
                    TERMINAL_PROGRESS,
                    context.startedAt,
                    timestamp(finished),
                    durationMs(context.started, finished),
                    null,
                    error);
            return publishTerminalLocked(context, timeout);
        }
    }

    private SimTaskResponseMessage finishCancelled(TaskContext context) {
        synchronized (context.lock) {
            if (context.terminalPublished) {
                return context.terminalMessage;
            }
            FutureTask<SimulationResult> future = context.future;
            if (future != null) {
                future.cancel(true);
            }
            Instant finished = Instant.now();
            SimTaskResponseMessage cancelled = buildMessage(context.request,
                    SimulationTaskStatus.CANCELLED,
                    TERMINAL_PROGRESS,
                    context.startedAt,
                    timestamp(finished),
                    durationMs(context.started, finished),
                    null,
                    null);
            return publishTerminalLocked(context, cancelled);
        }
    }

    private SimTaskResponseMessage finishFailed(TaskContext context, SimulationException error) {
        synchronized (context.lock) {
            if (context.terminalPublished) {
                return context.terminalMessage;
            }
            return publishFailedLocked(context, error);
        }
    }

    private SimTaskResponseMessage publishFailedLocked(TaskContext context, SimulationException error) {
        Instant finished = Instant.now();
        SimTaskResponseMessage failed = buildMessage(context.request,
                SimulationTaskStatus.FAILED,
                TERMINAL_PROGRESS,
                context.startedAt,
                timestamp(finished),
                durationMs(context.started, finished),
                null,
                error.toPayload());
        return publishTerminalLocked(context, failed);
    }

    private SimTaskResponseMessage publishCancelledBeforeStart(SimTaskRequestMessage request) {
        Instant now = Instant.now();
        String at = timestamp(now);
        SimTaskResponseMessage cancelled = buildMessage(request,
                SimulationTaskStatus.CANCELLED,
                TERMINAL_PROGRESS,
                at,
                at,
                0L,
                null,
                null);
        rememberTerminal(cancelled);
        publisher.publish(cancelled);
        return cancelled;
    }

    private SimTaskResponseMessage publishFailedWithoutContext(SimTaskRequestMessage request,
                                                               Instant started,
                                                               SimulationException error) {
        Instant finished = Instant.now();
        SimTaskResponseMessage failed = buildMessage(request,
                SimulationTaskStatus.FAILED,
                TERMINAL_PROGRESS,
                timestamp(started),
                timestamp(finished),
                durationMs(started, finished),
                null,
                error.toPayload());
        rememberTerminal(failed);
        publisher.publish(failed);
        return failed;
    }

    private SimTaskResponseMessage publishTerminalLocked(TaskContext context, SimTaskResponseMessage message) {
        context.terminalPublished = true;
        context.terminalMessage = message;
        cancelledTaskIds.remove(context.taskKey);
        rememberTerminal(message);
        publisher.publish(message);
        return message;
    }

    private void rememberTerminal(SimTaskResponseMessage message) {
        stateStore.putTerminal(message);
        stateStore.putView(new SimulationTaskStatusView(
                message.taskId(),
                message.status(),
                message.progressPercent(),
                message.finishedAt(),
                message.error()));
        stateStore.clearCancelled(message.taskId());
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

    private static UUID taskKey(String taskId) {
        try {
            return UUID.fromString(taskId);
        } catch (IllegalArgumentException e) {
            return UUID.nameUUIDFromBytes(("sim-task:" + taskId).getBytes(StandardCharsets.UTF_8));
        }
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
