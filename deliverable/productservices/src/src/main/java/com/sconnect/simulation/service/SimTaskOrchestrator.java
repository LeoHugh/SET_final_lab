package com.sconnect.simulation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.powsybl.iidm.network.Network;
import com.sconnect.simulation.config.SimulationProperties;
import com.sconnect.simulation.model.SimulationContracts;
import com.sconnect.simulation.model.SimulationContracts.EngineMetadata;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowRequestParameters;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowResultDto;
import com.sconnect.simulation.model.SimulationContracts.ModelRef;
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
    private final NetworkModelLoader modelLoader;
    private final TaskResponsePublisher publisher;
    private final ObjectMapper objectMapper;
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
                               NetworkModelLoader modelLoader) {
        this(storage, solver, publisherProvider.getIfAvailable(() -> message -> { }), objectMapper, properties, modelLoader);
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
        this.storage = storage;
        this.solver = solver;
        this.modelLoader = modelLoader;
        this.publisher = publisher;
        this.objectMapper = objectMapper;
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
            if (request.taskType() != SimulationTaskType.LOAD_FLOW) {
                throw new SimulationException("SIM-501-001",
                        "Task type is not available in this release",
                        false,
                        "INTERNAL_ERROR",
                        Map.of("taskType", String.valueOf(request.taskType())));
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
            SimulationResult result;
            if (SOURCE_TYPE_UPLOAD.equals(model.sourceType())) {
                result = solveUploadModel(model, taskId, parameters);
            } else {
                byte[] modelBytes = storage.read(model.objectKey(), model.sha256());
                if (modelBytes.length > MAX_MODEL_BYTES) {
                    throw new SimulationException("SIM-400-004",
                            "Model file exceeds the 20 MB limit",
                            false,
                            "INVALID_MODEL",
                            Map.of("sizeBytes", modelBytes.length));
                }
                result = solver.solve(modelBytes, taskId, model.modelId(), model.sha256(), parameters);
            }
            byte[] resultJson = objectMapper.writeValueAsBytes(result);
            SharedStorageService.ResultWrite written = storage.writeResult(taskId, resultJson);
            LoadFlowResultDto loadFlow = result.loadFlow();
            TaskResultSummary summary = new TaskResultSummary(
                    loadFlow.converged(),
                    loadFlow.iterationCount(),
                    loadFlow.summary().totalGenerationMw(),
                    loadFlow.summary().totalLoadMw(),
                    loadFlow.summary().totalLossMw(),
                    loadFlow.summary().busCount(),
                    loadFlow.summary().branchCount(),
                    result.violations().size(),
                    0,
                    0);
            Instant finished = Instant.now();
            TaskResultReference reference = new TaskResultReference(written.objectKey(), written.sha256(), null, summary);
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

    private SimulationResult solveUploadModel(ModelRef model,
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
        return solver.solve(network, taskId, model.modelId(), model.sha256(), parameters);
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
