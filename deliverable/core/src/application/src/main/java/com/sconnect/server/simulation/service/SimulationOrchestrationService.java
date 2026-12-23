// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.sconnect.common.util.JacksonUtil;
import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.dao.SimulationRepository;
import com.sconnect.server.simulation.dao.SimulationRepository.ModelRow;
import com.sconnect.server.simulation.dao.SimulationRepository.OutboxRow;
import com.sconnect.server.simulation.dao.SimulationRepository.PageResult;
import com.sconnect.server.simulation.dao.SimulationRepository.TaskRow;
import com.sconnect.server.simulation.kafka.CoreSimulationKafkaBridge;
import com.sconnect.server.simulation.model.CoreSimulationContracts.BuiltInCase;
import com.sconnect.server.simulation.model.CoreSimulationContracts.BuiltInCaseDescriptor;
import com.sconnect.server.simulation.model.CoreSimulationContracts.CancelResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.DiagramReference;
import com.sconnect.server.simulation.model.CoreSimulationContracts.DiagramType;
import com.sconnect.server.simulation.model.CoreSimulationContracts.Features;
import com.sconnect.server.simulation.model.CoreSimulationContracts.GridModelPageResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.GridModelResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ModelFormat;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ModelRef;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ModelSourceType;
import static com.sconnect.server.simulation.model.CoreSimulationContracts.SCHEMA_VERSION;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimTaskRequestMessage;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimTaskResponseMessage;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorCode;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationResult;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskPageResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskStatus;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskStatusView;
import com.sconnect.server.simulation.model.CoreSimulationContracts.TaskResultReference;
import com.sconnect.server.simulation.model.CoreSimulationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Orchestrates all 12 frozen {@code /api/simulation/**} paths: P1..P6 task submission,
 * model registry, result lookup and the {@code sim.task.res} state machine
 * (monotonic DB update -> WebSocket push -> violation stub on SUCCEEDED).
 */
@Service
public class SimulationOrchestrationService {

    private static final Logger log = LoggerFactory.getLogger(SimulationOrchestrationService.class);
    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;

    private final CoreSimulationProperties properties;
    private final SimulationInternalClient internalClient;
    private final CoreSharedStorageService storageService;
    private final SimulationRepository repository;
    private final SimulationParameterValidator validator;
    private final SimulationViolationStubService violationStubService;
    private final SimulationWsNotifier wsNotifier;
    private final CoreSimulationKafkaBridge kafkaBridge;

    public SimulationOrchestrationService(CoreSimulationProperties properties,
                                          SimulationInternalClient internalClient,
                                          CoreSharedStorageService storageService,
                                          SimulationRepository repository,
                                          SimulationParameterValidator validator,
                                          SimulationViolationStubService violationStubService,
                                          SimulationWsNotifier wsNotifier,
                                          CoreSimulationKafkaBridge kafkaBridge) {
        this.properties = properties;
        this.internalClient = internalClient;
        this.storageService = storageService;
        this.repository = repository;
        this.validator = validator;
        this.violationStubService = violationStubService;
        this.wsNotifier = wsNotifier;
        this.kafkaBridge = kafkaBridge;
    }

    // --- features & built-in models ---

    public Features getFeatures() {
        return new Features(properties.isCustomModelEnabled(), true, properties.isN1Enabled(),
                properties.isDiagramEnabled(), properties.isCancelEnabled());
    }

    public List<BuiltInCaseDescriptor> listBuiltInCases() {
        return internalClient.listBuiltIn();
    }

    public byte[] getBuiltInXiidm(String caseCode) {
        return internalClient.fetchBuiltInXiidm(requireBuiltInCase(caseCode).name());
    }

    public GridModelResponse instantiateBuiltIn(UUID tenantId, UUID userId, String caseCode) {
        BuiltInCase builtInCase = requireBuiltInCase(caseCode);
        BuiltInCaseDescriptor descriptor = internalClient.listBuiltIn().stream()
                .filter(item -> item.caseCode() == builtInCase)
                .findFirst()
                .orElseThrow(() -> CoreSimulationException.modelNotFound(caseCode));
        byte[] xiidm = internalClient.fetchBuiltInXiidm(builtInCase.name());
        String actualSha = CoreSharedStorageService.sha256Hex(xiidm);
        if (descriptor.sha256() != null && !descriptor.sha256().equalsIgnoreCase(actualSha)) {
            throw CoreSimulationException.invalidModelFile("Built-in case SHA-256 mismatch", caseCode);
        }
        UUID modelId = UUID.randomUUID();
        CoreSharedStorageService.StoredModel stored = storageService.writeModel(tenantId, modelId, xiidm);
        long now = System.currentTimeMillis();
        ModelRow model = new ModelRow(modelId, tenantId,
                descriptor.name() == null || descriptor.name().isBlank() ? builtInCase.name() : descriptor.name(),
                ModelSourceType.BUILT_IN, builtInCase,
                descriptor.format() == null ? ModelFormat.XIIDM : descriptor.format(),
                stored.objectKey(), stored.sha256(), stored.sizeBytes(),
                descriptor.busCount(), descriptor.branchCount(), descriptor.generatorCount(),
                false, userId, now);
        repository.insertModel(model);
        return model.toResponse();
    }

    public GridModelResponse uploadModel() {
        throw CoreSimulationException.featureNotAvailable("customModelUpload");
    }

    // --- model registry ---

    public GridModelPageResponse listModels(UUID tenantId, int page, int size, String sourceType, String format,
                                            boolean includeDeleted) {
        int safePage = Math.max(page, 0);
        int safeSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
        ModelSourceType source = parseEnum(ModelSourceType.class, sourceType, "sourceType");
        ModelFormat modelFormat = parseEnum(ModelFormat.class, format, "format");
        PageResult<ModelRow> result = repository.listModels(tenantId, safePage, safeSize, source, modelFormat,
                includeDeleted);
        List<GridModelResponse> items = result.items().stream().map(ModelRow::toResponse).toList();
        return new GridModelPageResponse(items, result.total(), safePage, safeSize);
    }

    public GridModelResponse getModel(UUID tenantId, UUID modelId) {
        return requireVisibleModel(tenantId, modelId).toResponse();
    }

    public void deleteModel(UUID tenantId, UUID modelId) {
        ModelRow model = requireVisibleModel(tenantId, modelId);
        if (!model.deleted()) {
            repository.softDeleteModel(modelId, tenantId);
        }
    }

    private ModelRow requireVisibleModel(UUID tenantId, UUID modelId) {
        ModelRow model = repository.findModelById(modelId)
                .orElseThrow(() -> CoreSimulationException.modelNotFound(modelId));
        if (model.tenantId() == null || !model.tenantId().equals(tenantId)) {
            throw CoreSimulationException.forbiddenTenant();
        }
        if (model.deleted()) {
            throw CoreSimulationException.modelNotFound(modelId);
        }
        return model;
    }

    // --- tasks ---

    public SimulationTaskResponse submitTask(UUID tenantId, UUID userId, JsonNode body, String traceId) {
        // P1: request syntax, modelId must be a UUID
        UUID modelId = SimulationParameterValidator.extractModelId(body);
        // P2: tenant concurrency + queue capacity
        long active = repository.countActiveTasks(tenantId);
        if (active >= (long) properties.getMaxConcurrent() + properties.getQueueCapacity()) {
            throw new CoreSimulationException(SimulationErrorCode.CAPACITY_EXCEEDED,
                    "Simulation capacity exceeded, please retry later",
                    Map.of("maxConcurrent", properties.getMaxConcurrent(),
                            "queueCapacity", properties.getQueueCapacity()));
        }
        // P3: model lookup (404/403) before any 501/400 check
        ModelRow model = requireVisibleModel(tenantId, modelId);
        // P4: feature gates (501) followed by strict field validation (400/422)
        SimulationParameterValidator.ValidatedTaskRequest validated = validator.validate(body);
        // P5: engine health check
        internalClient.assertHealthy();
        // P6: persist task + outbox, then publish sim.task.req
        long now = System.currentTimeMillis();
        UUID taskId = UUID.randomUUID();
        String taskTraceId = traceId == null || traceId.isBlank() ? UUID.randomUUID().toString() : traceId;
        TaskRow task = new TaskRow(taskId, tenantId, model.id(), model.sha256(), validated.name(),
                validated.taskType(), SimulationTaskStatus.PENDING, 0,
                JacksonUtil.writeValueAsString(validated.parameters()), null, null, null, null, null,
                null, null, null, null, null, taskTraceId, userId, now, null, null, null, now,
                model.sourceType(), model.format());
        SimTaskRequestMessage request = new SimTaskRequestMessage(SCHEMA_VERSION, UUID.randomUUID().toString(),
                taskId.toString(), tenantId == null ? null : tenantId.toString(),
                userId == null ? null : userId.toString(), taskTraceId, 1, Instant.ofEpochMilli(now).toString(),
                validated.taskType(),
                new ModelRef(model.id().toString(), model.sourceType(), model.format(), model.builtInCase(),
                        model.objectKey(), model.sha256(), model.sizeBytes()),
                validated.parameters());
        OutboxRow outbox = new OutboxRow(UUID.randomUUID(), taskId, properties.getKafka().getRequestTopic(),
                taskId.toString(), JacksonUtil.writeValueAsString(request), "PENDING", 0, now, now);
        repository.insertTaskWithOutbox(task, outbox);
        publishTaskRequest(taskId, request);
        return task.toResponse();
    }

    private void publishTaskRequest(UUID taskId, SimTaskRequestMessage request) {
        if (!properties.getKafka().isEnabled()) {
            log.info("Simulation Kafka disabled; task {} stays queued in simulation_outbox", taskId);
            return;
        }
        if (kafkaBridge.publishTaskRequest(request)) {
            repository.updateOutboxStatus(taskId, "SENT", 1);
            return;
        }
        repository.updateOutboxStatus(taskId, "PENDING", 1);
        throw new CoreSimulationException(SimulationErrorCode.DEPENDENCY_UNAVAILABLE,
                "Failed to enqueue simulation task for processing", Map.of("taskId", taskId.toString()));
    }

    public SimulationTaskPageResponse listTasks(UUID tenantId, int page, int size, String status, UUID modelId) {
        int safePage = Math.max(page, 0);
        int safeSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
        SimulationTaskStatus statusFilter = parseEnum(SimulationTaskStatus.class, status, "status");
        PageResult<TaskRow> result = repository.listTasks(tenantId, safePage, safeSize, statusFilter, modelId);
        List<SimulationTaskResponse> items = result.items().stream().map(TaskRow::toResponse).toList();
        return new SimulationTaskPageResponse(items, result.total(), safePage, safeSize);
    }

    public SimulationTaskResponse getTask(UUID tenantId, UUID taskId) {
        return requireTask(tenantId, taskId).toResponse();
    }

    public SimulationTaskStatusView getTaskStatus(UUID tenantId, UUID taskId) {
        return requireTask(tenantId, taskId).toStatusView();
    }

    public CancelResponse cancelTask(UUID tenantId, UUID taskId) {
        if (!properties.isCancelEnabled()) {
            throw CoreSimulationException.featureNotAvailable("cancelEnabled");
        }
        TaskRow task = requireTask(tenantId, taskId);
        log.debug("Cancel requested for task {} in status {}", task.id(), task.status());
        throw CoreSimulationException.featureNotAvailable("cancelEnabled");
    }

    public SimulationResult getTaskResult(UUID tenantId, UUID taskId) {
        TaskRow task = requireTask(tenantId, taskId);
        if (task.status() != SimulationTaskStatus.SUCCEEDED) {
            throw CoreSimulationException.stateConflict(
                    "Simulation result is not available in the current task state",
                    Map.of("taskId", taskId.toString(), "status", task.status() == null ? "UNKNOWN" : task.status().name()));
        }
        byte[] bytes = storageService.readResult(taskId.toString());
        try {
            return JacksonUtil.fromBytes(bytes, SimulationResult.class);
        } catch (RuntimeException e) {
            log.error("Failed to parse simulation result for task {}: {}", taskId, e.getMessage());
            throw CoreSimulationException.internalError();
        }
    }

    public byte[] getTaskDiagram(UUID tenantId, UUID taskId) {
        if (!properties.isDiagramEnabled()) {
            throw CoreSimulationException.featureNotAvailable("diagramEnabled");
        }
        TaskRow task = requireTask(tenantId, taskId);
        log.debug("Diagram requested for task {} in status {}", task.id(), task.status());
        throw CoreSimulationException.featureNotAvailable("diagramEnabled");
    }

    private TaskRow requireTask(UUID tenantId, UUID taskId) {
        TaskRow task = repository.findTaskById(taskId)
                .orElseThrow(() -> CoreSimulationException.taskNotFound(taskId));
        if (task.tenantId() == null || !task.tenantId().equals(tenantId)) {
            throw CoreSimulationException.forbiddenTenant();
        }
        return task;
    }

    // --- sim.task.res state machine ---

    public boolean handleTaskResponse(String payloadJson) {
        if (payloadJson == null || payloadJson.isBlank()) {
            return false;
        }
        SimTaskResponseMessage message;
        try {
            message = JacksonUtil.fromString(payloadJson, SimTaskResponseMessage.class);
        } catch (RuntimeException e) {
            log.error("Malformed sim.task.res payload: {}", e.getMessage());
            return false;
        }
        return handleTaskResponse(message);
    }

    public boolean handleTaskResponse(SimTaskResponseMessage message) {
        if (message == null || message.taskId() == null) {
            return false;
        }
        UUID taskId;
        try {
            taskId = UUID.fromString(message.taskId());
        } catch (IllegalArgumentException e) {
            log.warn("Ignoring sim.task.res with invalid taskId {}", message.taskId());
            return false;
        }
        TaskRow existing = repository.findTaskById(taskId).orElse(null);
        if (existing == null) {
            log.warn("Ignoring sim.task.res for unknown task {}", taskId);
            return false;
        }
        if (message.tenantId() != null && existing.tenantId() != null
                && !existing.tenantId().toString().equals(message.tenantId())) {
            log.warn("Ignoring sim.task.res for task {} with mismatched tenant", taskId);
            return false;
        }
        SimulationTaskStatus newStatus = message.status() == null ? existing.status() : message.status();
        long now = System.currentTimeMillis();
        String summaryJson = existing.summaryJson();
        String resultObjectKey = existing.resultObjectKey();
        String resultSha256 = existing.resultSha256();
        String diagramSldKey = existing.diagramSldKey();
        String diagramNadKey = existing.diagramNadKey();
        if (message.result() != null) {
            TaskResultReference reference = message.result();
            if (reference.resultObjectKey() != null) {
                resultObjectKey = reference.resultObjectKey();
            }
            if (reference.resultSha256() != null) {
                resultSha256 = reference.resultSha256();
            }
            DiagramReference diagram = reference.diagram();
            if (diagram != null) {
                if (diagram.type() == DiagramType.NAD) {
                    diagramNadKey = diagram.objectKey();
                } else {
                    diagramSldKey = diagram.objectKey();
                }
            }
            summaryJson = JacksonUtil.writeValueAsString(reference);
        }
        String errorCode = existing.errorCode();
        String errorReason = existing.errorReason();
        String errorMessage = existing.errorMessage();
        Boolean errorRetryable = existing.errorRetryable();
        if (message.error() != null) {
            errorCode = message.error().code() == null ? errorCode : message.error().code().getCode();
            errorReason = message.error().reason();
            errorMessage = message.error().message();
            errorRetryable = message.error().retryable();
        }
        String engineJson = message.engine() != null
                ? JacksonUtil.writeValueAsString(message.engine()) : existing.engineJson();
        Long startedTime = message.startedAt() != null ? parseIso(message.startedAt()) : existing.startedTime();
        Long finishedTime = message.finishedAt() != null ? parseIso(message.finishedAt()) : existing.finishedTime();
        Long durationMs = message.durationMs() != null ? message.durationMs() : existing.durationMs();
        String traceId = message.traceId() == null || message.traceId().isBlank()
                ? existing.traceId() : message.traceId();
        TaskRow update = new TaskRow(existing.id(), existing.tenantId(), existing.modelId(), existing.modelSha256(),
                existing.name(), existing.taskType(), newStatus, message.progressPercent(),
                existing.parametersJson(), summaryJson, resultObjectKey, resultSha256, diagramSldKey,
                diagramNadKey, errorCode, errorReason, errorMessage, errorRetryable, engineJson, traceId,
                existing.createdBy(), existing.createdTime(), startedTime, finishedTime, durationMs, now,
                existing.modelSourceType(), existing.modelFormat());
        if (!repository.updateStatusMonotonic(update)) {
            log.debug("Ignoring sim.task.res for task {} already in terminal state", taskId);
            return false;
        }
        String tenantId = existing.tenantId() == null ? message.tenantId() : existing.tenantId().toString();
        wsNotifier.notifyStatus(tenantId, taskId.toString(), newStatus, message.progressPercent(),
                Instant.ofEpochMilli(now).toString(), errorCode, traceId);
        if (newStatus == SimulationTaskStatus.SUCCEEDED) {
            triggerViolationStub(existing, message);
        }
        return true;
    }

    private void triggerViolationStub(TaskRow task, SimTaskResponseMessage message) {
        if (!properties.isAlertStub()) {
            return;
        }
        try {
            String resultJson = storageService.readResultText(task.id().toString());
            violationStubService.recordViolations(
                    task.tenantId() == null ? message.tenantId() : task.tenantId().toString(),
                    task.id().toString(),
                    task.modelId() == null ? null : task.modelId().toString(),
                    resultJson);
        } catch (RuntimeException e) {
            log.warn("Simulation violation stub skipped for task {}: {}", task.id(), e.getMessage());
        }
    }

    // --- helpers ---

    private static BuiltInCase requireBuiltInCase(String caseCode) {
        if (caseCode == null || caseCode.isBlank()) {
            throw CoreSimulationException.modelNotFound(caseCode);
        }
        try {
            return BuiltInCase.valueOf(caseCode);
        } catch (IllegalArgumentException e) {
            throw CoreSimulationException.modelNotFound(caseCode);
        }
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException e) {
            throw CoreSimulationException.badRequest(field + " is invalid", field, value,
                    "valid " + type.getSimpleName() + " value");
        }
    }

    private static Long parseIso(String value) {
        try {
            return Instant.parse(value).toEpochMilli();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
