// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.queue.util.ScCoreComponent;
import com.fasterxml.jackson.databind.JsonNode;
import com.sconnect.common.util.JacksonUtil;
import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.common.data.id.UserId;
import com.sconnect.server.common.data.security.Authority;
import com.sconnect.server.service.security.model.SecurityUser;
import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.dao.SimulationRepository;
import com.sconnect.server.simulation.dao.SimulationRepository.ModelRow;
import com.sconnect.server.simulation.dao.SimulationRepository.IdempotencyRow;
import com.sconnect.server.simulation.dao.SimulationRepository.OutboxRow;
import com.sconnect.server.simulation.dao.SimulationRepository.PageResult;
import com.sconnect.server.simulation.dao.SimulationRepository.TaskRow;
import com.sconnect.server.simulation.kafka.CoreSimulationKafkaBridge;
import com.sconnect.server.simulation.model.CoreSimulationContracts.AdjustmentElementType;
import com.sconnect.server.simulation.model.CoreSimulationContracts.BuiltInCase;
import com.sconnect.server.simulation.model.CoreSimulationContracts.BuiltInCaseDescriptor;
import com.sconnect.server.simulation.model.CoreSimulationContracts.CancelResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ContingencyElementType;
import com.sconnect.server.simulation.model.CoreSimulationContracts.DiagramReference;
import com.sconnect.server.simulation.model.CoreSimulationContracts.DiagramType;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ElementSummary;
import com.sconnect.server.simulation.model.CoreSimulationContracts.Features;
import com.sconnect.server.simulation.model.CoreSimulationContracts.GridModelPageResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.GridModelResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ModelFormat;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ModelRef;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ModelSourceType;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ModelValidationResponse;
import static com.sconnect.server.simulation.model.CoreSimulationContracts.SCHEMA_VERSION;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimTaskRequestMessage;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimTaskResponseMessage;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorCode;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationResult;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskPageResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskStatus;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskStatusView;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskType;
import com.sconnect.server.simulation.model.CoreSimulationContracts.TaskResultReference;
import com.sconnect.server.simulation.model.CoreSimulationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Orchestrates all 12 frozen {@code /api/simulation/**} paths: P1..P6 task submission,
 * model registry, result lookup and the {@code sim.task.res} state machine
 * (violation stub on SUCCEEDED -> monotonic DB update -> WebSocket push) so the 1:1 alarm
 * records are visible before a task is observable as SUCCEEDED (BUG-SIM-0010).
 */
@ScCoreComponent
@Service
public class SimulationOrchestrationService {

    private static final Logger log = LoggerFactory.getLogger(SimulationOrchestrationService.class);
    private static final Logger AUDIT_LOG = LoggerFactory.getLogger("SIMULATION_MODEL_AUDIT");
    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;
    private static final long MAX_MODEL_SIZE_BYTES = 20L * 1024L * 1024L;
    private static final int XXE_SCAN_PREFIX_BYTES = 64 * 1024;
    private static final int MAX_MODEL_NAME_LENGTH = 128;
    private static final long REPLAY_COMMIT_WAIT_MILLIS = 1000L;
    private static final long REPLAY_POLL_INTERVAL_MILLIS = 25L;

    private final CoreSimulationProperties properties;
    private final SimulationInternalClient internalClient;
    private final CoreSharedStorageService storageService;
    private final SimulationRepository repository;
    private final SimulationParameterValidator validator;
    private final SimulationViolationStubService violationStubService;
    private final SimulationWsNotifier wsNotifier;
    private final CoreSimulationKafkaBridge kafkaBridge;
    private final SimulationOpsAndGovernanceService opsAuditService;
    private final SimulationClusterAdmissionService admissionService;

    public SimulationOrchestrationService(CoreSimulationProperties properties,
                                          SimulationInternalClient internalClient,
                                          CoreSharedStorageService storageService,
                                          SimulationRepository repository,
                                          SimulationParameterValidator validator,
                                          SimulationViolationStubService violationStubService,
                                          SimulationWsNotifier wsNotifier,
                                          CoreSimulationKafkaBridge kafkaBridge) {
        this(properties, internalClient, storageService, repository, validator,
                violationStubService, wsNotifier, kafkaBridge, (SimulationOpsAndGovernanceService) null, null);
    }

    @Autowired
    public SimulationOrchestrationService(CoreSimulationProperties properties,
                                          SimulationInternalClient internalClient,
                                          CoreSharedStorageService storageService,
                                          SimulationRepository repository,
                                          SimulationParameterValidator validator,
                                          SimulationViolationStubService violationStubService,
                                          SimulationWsNotifier wsNotifier,
                                          CoreSimulationKafkaBridge kafkaBridge,
                                          ObjectProvider<SimulationOpsAndGovernanceService> opsAuditProvider,
                                          ObjectProvider<SimulationClusterAdmissionService> admissionProvider) {
        this(properties, internalClient, storageService, repository, validator,
                violationStubService, wsNotifier, kafkaBridge,
                opsAuditProvider == null ? null : opsAuditProvider.getIfAvailable(),
                admissionProvider == null ? null : admissionProvider.getIfAvailable());
    }

    public SimulationOrchestrationService(CoreSimulationProperties properties,
                                          SimulationInternalClient internalClient,
                                          CoreSharedStorageService storageService,
                                          SimulationRepository repository,
                                          SimulationParameterValidator validator,
                                          SimulationViolationStubService violationStubService,
                                          SimulationWsNotifier wsNotifier,
                                          CoreSimulationKafkaBridge kafkaBridge,
                                          SimulationOpsAndGovernanceService opsAuditService) {
        this(properties, internalClient, storageService, repository, validator,
                violationStubService, wsNotifier, kafkaBridge, opsAuditService, null);
    }

    public SimulationOrchestrationService(CoreSimulationProperties properties,
                                          SimulationInternalClient internalClient,
                                          CoreSharedStorageService storageService,
                                          SimulationRepository repository,
                                          SimulationParameterValidator validator,
                                          SimulationViolationStubService violationStubService,
                                          SimulationWsNotifier wsNotifier,
                                          CoreSimulationKafkaBridge kafkaBridge,
                                          SimulationOpsAndGovernanceService opsAuditService,
                                          SimulationClusterAdmissionService admissionService) {
        this.properties = properties;
        this.internalClient = internalClient;
        this.storageService = storageService;
        this.repository = repository;
        this.validator = validator;
        this.violationStubService = violationStubService;
        this.wsNotifier = wsNotifier;
        this.kafkaBridge = kafkaBridge;
        this.opsAuditService = opsAuditService;
        this.admissionService = admissionService;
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

    public GridModelResponse uploadModel(SecurityUser user, MultipartFile file, String name) {
        UUID tenantId = user == null ? null : tenantIdOf(user);
        UUID userId = user == null ? null : userIdOf(user);
        String traceId = UUID.randomUUID().toString();

        // P2: capability switch precedes request validation
        if (!properties.isCustomModelEnabled()) {
            auditReject(tenantId, userId, null, sizeOf(file),
                    SimulationErrorCode.FEATURE_NOT_AVAILABLE.getCode(), traceId);
            throw CoreSimulationException.featureNotAvailable("customModelUpload");
        }
        if (file == null) {
            auditReject(tenantId, userId, null, null, SimulationErrorCode.INVALID_ARGUMENT.getCode(), traceId);
            throw CoreSimulationException.badRequest("file is required", "file", null, "multipart file");
        }
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || originalFilename.isBlank()) {
            auditReject(tenantId, userId, null, sizeOf(file), SimulationErrorCode.INVALID_ARGUMENT.getCode(), traceId);
            throw CoreSimulationException.badRequest("file name is required", "file", originalFilename,
                    "non-blank file name");
        }
        String trimmedName = null;
        if (name != null) {
            trimmedName = name.trim();
            if (trimmedName.isEmpty() || trimmedName.length() > MAX_MODEL_NAME_LENGTH) {
                auditReject(tenantId, userId, null, sizeOf(file), SimulationErrorCode.INVALID_ARGUMENT.getCode(), traceId);
                throw CoreSimulationException.badRequest("name must be 1..128 non-blank characters", "name", name,
                        "1..128 non-blank characters");
            }
        }
        long sizeBytes = file.getSize();

        // P4: file name safety, format whitelist, size limit, content inspection in that order
        if (isUnsafeFilename(originalFilename)) {
            auditReject(tenantId, userId, null, sizeBytes, SimulationErrorCode.INVALID_MODEL_FILE.getCode(), traceId);
            throw CoreSimulationException.invalidModelFileField("Model file name is not allowed", "file", originalFilename);
        }
        int lastDot = originalFilename.lastIndexOf('.');
        String extension = lastDot >= 0 && lastDot < originalFilename.length() - 1
                ? originalFilename.substring(lastDot + 1).toLowerCase(Locale.ROOT) : "";
        ModelFormat format = switch (extension) {
            case "xiidm" -> ModelFormat.XIIDM;
            case "cdf" -> ModelFormat.IEEE_CDF;
            case "m" -> ModelFormat.MATPOWER;
            default -> null;
        };
        if (format == null) {
            auditReject(tenantId, userId, null, sizeBytes, SimulationErrorCode.UNSUPPORTED_MODEL_FORMAT.getCode(), traceId);
            throw CoreSimulationException.unsupportedModelFormat("Unsupported model file format", originalFilename);
        }
        if (sizeBytes > MAX_MODEL_SIZE_BYTES) {
            auditReject(tenantId, userId, null, sizeBytes, SimulationErrorCode.MODEL_FILE_TOO_LARGE.getCode(), traceId);
            throw CoreSimulationException.modelFileTooLarge("Uploaded model file exceeds the 20 MB limit",
                    sizeBytes, MAX_MODEL_SIZE_BYTES);
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            auditReject(tenantId, userId, null, sizeBytes, SimulationErrorCode.INVALID_MODEL_FILE.getCode(), traceId);
            throw new CoreSimulationException(SimulationErrorCode.INVALID_MODEL_FILE,
                    "Unable to read uploaded model file", Map.of("field", "file"));
        }
        if (bytes == null) {
            bytes = new byte[0];
        }
        String sha256 = CoreSharedStorageService.sha256Hex(bytes);
        long actualSize = bytes.length;
        if (actualSize == 0) {
            auditReject(tenantId, userId, sha256, actualSize, SimulationErrorCode.INVALID_MODEL_FILE.getCode(), traceId);
            throw CoreSimulationException.invalidModelFileField("Model file is empty", "file", originalFilename);
        }
        if (containsXxeSignature(bytes)) {
            auditReject(tenantId, userId, sha256, actualSize, SimulationErrorCode.INVALID_MODEL_FILE.getCode(), traceId);
            throw CoreSimulationException.invalidModelFileField(
                    "Model file contains forbidden XML external entity constructs", "file", originalFilename);
        }

        String resolvedName = trimmedName != null ? trimmedName : deriveModelName(originalFilename, lastDot);
        UUID modelId = UUID.randomUUID();
        CoreSharedStorageService.StoredModel stored;
        try {
            stored = storageService.writeModel(tenantId, modelId, format.name(), bytes);
        } catch (RuntimeException e) {
            String code = e instanceof CoreSimulationException c
                    ? c.getSimulationErrorCode().getCode() : SimulationErrorCode.INTERNAL_ERROR.getCode();
            auditReject(tenantId, userId, sha256, actualSize, code, traceId);
            throw e;
        }
        ModelValidationResponse validation;
        try {
            validation = internalClient.validateModel(format.name(), stored.objectKey(), stored.sha256());
            if (validation == null) {
                throw CoreSimulationException.serviceUnavailable();
            }
        } catch (RuntimeException e) {
            String code = e instanceof CoreSimulationException c
                    ? c.getSimulationErrorCode().getCode() : SimulationErrorCode.INTERNAL_ERROR.getCode();
            try {
                storageService.deleteObject(stored.objectKey());
            } catch (RuntimeException cleanupFailure) {
                log.warn("Failed to delete rejected model object {}: {}", stored.objectKey(), cleanupFailure.getMessage());
            }
            auditReject(tenantId, userId, stored.sha256(), stored.sizeBytes(), code, traceId);
            throw e;
        }

        long now = System.currentTimeMillis();
        ModelRow model = new ModelRow(modelId, tenantId, resolvedName, ModelSourceType.UPLOAD, null, format,
                stored.objectKey(), stored.sha256(), stored.sizeBytes(),
                validation.busCount(), validation.branchCount(), validation.generatorCount(),
                false, userId, now);
        repository.insertModel(model);
        internalClient.cacheElementSummary(modelId, stored.sha256(), validation.elementSummary());
        auditSuccess(tenantId, userId, stored.sha256(), stored.sizeBytes(), modelId, format, traceId);
        return model.toResponse();
    }

    private static boolean isUnsafeFilename(String filename) {
        String lower = filename.toLowerCase(Locale.ROOT);
        return lower.contains("..") || lower.contains("/") || lower.contains("\\")
                || lower.contains("%2e") || filename.indexOf('\0') >= 0;
    }

    private static boolean containsXxeSignature(byte[] bytes) {
        int length = Math.min(bytes.length, XXE_SCAN_PREFIX_BYTES);
        String prefix = new String(bytes, 0, length, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        return prefix.contains("<!doctype") || prefix.contains("<!entity")
                || prefix.contains("xi:include") || prefix.contains("http://www.w3.org/2001/xinclude");
    }

    private static String deriveModelName(String filename, int lastDot) {
        String base = lastDot > 0 ? filename.substring(0, lastDot) : filename;
        String trimmed = base.trim();
        if (trimmed.isEmpty()) {
            trimmed = filename.trim();
        }
        if (trimmed.length() > MAX_MODEL_NAME_LENGTH) {
            trimmed = trimmed.substring(0, MAX_MODEL_NAME_LENGTH);
        }
        return trimmed;
    }

    private static UUID tenantIdOf(SecurityUser user) {
        TenantId tenantId = user.getTenantId();
        return tenantId == null ? null : tenantId.getId();
    }

    private static UUID userIdOf(SecurityUser user) {
        UserId id = user.getId();
        return id == null ? null : id.getId();
    }

    private static Long sizeOf(MultipartFile file) {
        return file == null ? null : file.getSize();
    }

    private static void auditReject(UUID tenantId, UUID userId, String sha256, Long sizeBytes,
                                    String code, String traceId) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("event", "SIMULATION_MODEL_UPLOAD_REJECTED");
        entry.put("tenantId", tenantId == null ? "" : tenantId.toString());
        entry.put("userId", userId == null ? "" : userId.toString());
        entry.put("sha256", sha256 == null ? "" : sha256);
        entry.put("sizeBytes", sizeBytes == null ? 0L : sizeBytes);
        entry.put("code", code);
        entry.put("traceId", traceId);
        AUDIT_LOG.info(JacksonUtil.writeValueAsString(entry));
    }

    private static void auditSuccess(UUID tenantId, UUID userId, String sha256, long sizeBytes,
                                     UUID modelId, ModelFormat format, String traceId) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("event", "SIMULATION_MODEL_UPLOAD_SUCCEEDED");
        entry.put("tenantId", tenantId == null ? "" : tenantId.toString());
        entry.put("userId", userId == null ? "" : userId.toString());
        entry.put("sha256", sha256 == null ? "" : sha256);
        entry.put("sizeBytes", sizeBytes);
        entry.put("modelId", modelId.toString());
        entry.put("format", format.name());
        entry.put("traceId", traceId);
        AUDIT_LOG.info(JacksonUtil.writeValueAsString(entry));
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
        return submitTask(tenantId, userId, body, traceId, null);
    }

    /**
     * Sprint 4 (4.4.5) PBI-21 / AC-21-4: submit with an optional explicit {@code Idempotency-Key}.
     * Frozen evaluation order preserved: 400 validation before 503 degradation before 409 conflict /
     * 429 capacity. Requests without a key always create an independent new task (never deduplicated).
     */
    public SimulationTaskResponse submitTask(UUID tenantId, UUID userId, JsonNode body, String traceId,
                                             String idempotencyKey) {
        String taskTraceId = traceId == null || traceId.isBlank() ? UUID.randomUUID().toString() : traceId;
        // P1: request syntax, modelId must be a UUID
        UUID modelId = SimulationParameterValidator.extractModelId(body);
        boolean clusterAdmission = isClusterAdmissionActive();
        if (!properties.isRateLimitEnabled() && !clusterAdmission) {
            // Sprint 1/2 compatibility path when SC_SIM_RATE_LIMIT_ENABLED=false
            long active = repository.countActiveTasks(tenantId);
            if (active >= (long) properties.getMaxConcurrent() + properties.getQueueCapacity()) {
                throw new CoreSimulationException(SimulationErrorCode.CAPACITY_EXCEEDED,
                        "Simulation capacity exceeded, please retry later",
                        Map.of("maxConcurrent", properties.getMaxConcurrent(),
                                "queueCapacity", properties.getQueueCapacity()));
            }
        }
        // P3: model lookup (404/403) before any 501/400/503/429 check
        ModelRow model = requireVisibleModel(tenantId, modelId);
        // P4: feature gates (501) followed by strict field validation (400/422) — invalid requests never consume capacity
        SimulationParameterValidator.ValidatedTaskRequest validated = validator.validate(body);
        validateAdjustmentsAgainstModel(model, validated.parameters());
        validateContingenciesAgainstModel(model, validated.taskType(), validated.parameters());
        // P5: degradation check (503 SIM-503-001 precedes 429 per Sprint 3 §2.6 / AC-14-11)
        try {
            internalClient.assertHealthy();
        } catch (CoreSimulationException e) {
            recordOpsEvent("SIMULATION_TASK_DEGRADED_REJECT", userId, tenantId, null,
                    "DEGRADED", SimulationErrorCode.SERVICE_UNAVAILABLE.getCode(), taskTraceId,
                    Map.of("healthyReplicas", 0));
            throw e;
        }
        UUID taskId = UUID.randomUUID();
        String normalizedIdemKey = SimulationClusterAdmissionService.normalizeKey(idempotencyKey);
        String payloadHash = clusterAdmission
                ? SimulationClusterAdmissionService.pipelineHash(body == null ? "null" : body.toString())
                : null;
        boolean reserved = false;
        if (clusterAdmission) {
            // P5b: atomic Redis idempotency (409/202 replay) + global capacity reservation (429)
            SimulationClusterAdmissionService.AdmissionDecision decision = admissionService.admit(
                    tenantId, userId, SimulationClusterAdmissionService.ROUTE_SUBMIT_TASK,
                    normalizedIdemKey, payloadHash, taskId);
            if (decision.isConflict()) {
                recordOpsEvent("SIMULATION_TASK_IDEMPOTENCY_CONFLICT", userId, tenantId, null,
                        "CONFLICT", SimulationErrorCode.TASK_STATE_CONFLICT.getCode(), taskTraceId,
                        Map.of("route", SimulationClusterAdmissionService.ROUTE_SUBMIT_TASK));
                throw idempotencyConflict();
            }
            if (decision.isHit()) {
                recordOpsEvent("SIMULATION_TASK_IDEMPOTENT_REPLAY", userId, tenantId,
                        decision.taskId() == null ? null : decision.taskId().toString(),
                        "ACCEPTED", null, taskTraceId,
                        Map.of("route", SimulationClusterAdmissionService.ROUTE_SUBMIT_TASK));
                return replayIdempotentTask(decision.taskId(), taskTraceId, tenantId, userId);
            }
            if (decision.isFull()) {
                Map<String, Object> details = Map.of(
                        "inFlight", decision.inFlight(),
                        "capacity", decision.capacity(),
                        "healthyReplicas", Math.max(1, internalClient.healthyReplicaCount()),
                        "maxConcurrent", properties.getMaxConcurrent(),
                        "queueCapacity", properties.getQueueCapacity());
                recordOpsEvent("SIMULATION_TASK_RATE_LIMITED", userId, tenantId, null,
                        "RATE_LIMITED", SimulationErrorCode.CAPACITY_EXCEEDED.getCode(), taskTraceId, details);
                throw new CoreSimulationException(SimulationErrorCode.CAPACITY_EXCEEDED,
                        "Simulation capacity exceeded, please retry later", details);
            }
            reserved = true;
        } else if (properties.isRateLimitEnabled()) {
            // P5b: Sprint 3 global in-flight capacity check (429 SIM-429-001, AC-14-2/14-3/14-11)
            int healthyReplicas = Math.max(1, internalClient.healthyReplicaCount());
            long capacity = (long) healthyReplicas * (properties.getMaxConcurrent() + properties.getQueueCapacity());
            long inFlight = repository.countGlobalActiveTasks();
            if (inFlight >= capacity) {
                Map<String, Object> details = Map.of(
                        "inFlight", inFlight,
                        "capacity", capacity,
                        "healthyReplicas", healthyReplicas,
                        "maxConcurrent", properties.getMaxConcurrent(),
                        "queueCapacity", properties.getQueueCapacity());
                recordOpsEvent("SIMULATION_TASK_RATE_LIMITED", userId, tenantId, null,
                        "RATE_LIMITED", SimulationErrorCode.CAPACITY_EXCEEDED.getCode(), taskTraceId, details);
                throw new CoreSimulationException(SimulationErrorCode.CAPACITY_EXCEEDED,
                        "Simulation capacity exceeded, please retry later", details);
            }
        }
        // P6: persist task + outbox, then publish sim.task.req
        long now = System.currentTimeMillis();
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
        boolean idempotentInsert = clusterAdmission && normalizedIdemKey != null;
        try {
            if (idempotentInsert) {
                repository.insertIdempotentTaskWithOutbox(task, outbox, new IdempotencyRow(
                        tenantId, userId, SimulationClusterAdmissionService.ROUTE_SUBMIT_TASK,
                        SimulationClusterAdmissionService.sha256Hex(normalizedIdemKey), payloadHash, taskId, now));
            } else {
                repository.insertTaskWithOutbox(task, outbox);
            }
        } catch (DataIntegrityViolationException e) {
            // Cross-core race lost on the DB unique constraint: no task/outbox row was committed.
            if (reserved) {
                releaseAdmission(taskId);
            }
            if (idempotentInsert) {
                admissionService.rollbackIdempotency(tenantId, userId,
                        SimulationClusterAdmissionService.ROUTE_SUBMIT_TASK, normalizedIdemKey, taskId);
                Optional<IdempotencyRow> existing = repository.findIdempotency(tenantId, userId,
                        SimulationClusterAdmissionService.ROUTE_SUBMIT_TASK,
                        SimulationClusterAdmissionService.sha256Hex(normalizedIdemKey));
                if (existing.isPresent()) {
                    IdempotencyRow row = existing.get();
                    if (payloadHash != null && payloadHash.equals(row.payloadHash())) {
                        return replayIdempotentTask(row.taskId(), taskTraceId, tenantId, userId);
                    }
                    throw idempotencyConflict();
                }
            }
            throw e;
        } catch (RuntimeException e) {
            if (reserved) {
                releaseAdmission(taskId);
            }
            if (idempotentInsert) {
                admissionService.rollbackIdempotency(tenantId, userId,
                        SimulationClusterAdmissionService.ROUTE_SUBMIT_TASK, normalizedIdemKey, taskId);
            }
            throw e;
        }
        publishTaskRequest(taskId, request);
        recordOpsEvent("SIMULATION_TASK_SUBMITTED", userId, tenantId, taskId.toString(),
                "ACCEPTED", null, taskTraceId, Map.of("taskType", validated.taskType().name()));
        return task.toResponse();
    }

    private boolean isClusterAdmissionActive() {
        return admissionService != null && admissionService.isActive();
    }

    private CoreSimulationException idempotencyConflict() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("header", SimulationClusterAdmissionService.IDEMPOTENCY_HEADER);
        details.put("route", SimulationClusterAdmissionService.ROUTE_SUBMIT_TASK);
        return new CoreSimulationException(SimulationErrorCode.TASK_STATE_CONFLICT,
                "Idempotency-Key was reused with a different request payload", details);
    }

    private SimulationTaskResponse replayIdempotentTask(UUID taskId, String traceId, UUID tenantId, UUID userId) {
        if (taskId == null) {
            log.warn("Idempotent replay without taskId (traceId={}); refusing to fabricate a response", traceId);
            throw CoreSimulationException.serviceUnavailable(
                    "Idempotent task is not committed yet, please retry later");
        }
        long deadlineNanos = System.nanoTime() + REPLAY_COMMIT_WAIT_MILLIS * 1_000_000L;
        while (true) {
            TaskRow row;
            try {
                Optional<TaskRow> existing = repository.findTaskById(taskId);
                row = existing == null ? null : existing.orElse(null);
            } catch (RuntimeException e) {
                log.warn("Unable to load idempotent task {} (traceId={}): {}", taskId, traceId, e.getMessage());
                throw CoreSimulationException.serviceUnavailable(
                        "Simulation task persistence is unavailable, please retry later");
            }
            if (row != null) {
                if (row.tenantId() == null || !row.tenantId().equals(tenantId)
                        || !Objects.equals(userId, row.createdBy())) {
                    log.warn("Idempotent replay task {} does not belong to tenant {} / user {} (traceId={})",
                            taskId, tenantId, userId, traceId);
                    throw CoreSimulationException.forbiddenTenant();
                }
                return row.toResponse();
            }
            if (System.nanoTime() >= deadlineNanos) {
                log.warn("Idempotent replay task {} was not committed within {} ms (traceId={})",
                        taskId, REPLAY_COMMIT_WAIT_MILLIS, traceId);
                throw CoreSimulationException.serviceUnavailable(
                        "Idempotent task is not committed yet, please retry later");
            }
            try {
                Thread.sleep(REPLAY_POLL_INTERVAL_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.warn("Interrupted while waiting for idempotent task {} commit (traceId={})", taskId, traceId);
                throw CoreSimulationException.serviceUnavailable(
                        "Interrupted while waiting for idempotent task commit");
            }
        }
    }

    private void releaseAdmission(UUID taskId) {
        if (!isClusterAdmissionActive() || taskId == null) {
            return;
        }
        try {
            admissionService.release(taskId);
        } catch (RuntimeException e) {
            log.warn("Unable to release admission reservation for task {}: {}", taskId, e.getMessage());
        }
    }

    private void recordOpsEvent(String action, UUID userId, UUID tenantId, String targetId,
                                String result, String reasonCode, String traceId, Map<String, Object> metadata) {
        if (opsAuditService != null) {
            opsAuditService.recordSystemEvent(action, userId, tenantId, targetId, result, reasonCode, traceId, metadata);
        }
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

    private void validateAdjustmentsAgainstModel(ModelRow model, JsonNode parameters) {
        if (parameters == null) {
            return;
        }
        JsonNode adjustments = parameters.get("adjustments");
        if (adjustments == null || adjustments.isNull() || !adjustments.isArray() || adjustments.isEmpty()) {
            return;
        }
        if (!properties.isAdjustmentsEnabled()) {
            throw CoreSimulationException.featureNotAvailable("adjustments");
        }
        ElementSummary summary = resolveElementSummary(model);
        for (int i = 0; i < adjustments.size(); i++) {
            JsonNode item = adjustments.get(i);
            String elementTypeText = item == null ? null : item.path("elementType").asText(null);
            String elementId = item == null ? null : item.path("elementId").asText(null);
            AdjustmentElementType elementType;
            try {
                elementType = AdjustmentElementType.valueOf(elementTypeText);
            } catch (RuntimeException e) {
                throw CoreSimulationException.badRequest("adjustment elementType is invalid",
                        "parameters.adjustments[" + i + "].elementType", elementTypeText, "LOAD or GENERATOR");
            }
            if (!summary.contains(elementType, elementId)) {
                throw CoreSimulationException.badRequest(
                        "adjustment element does not exist in the target model or has a mismatched elementType",
                        "parameters.adjustments[" + i + "].elementId", elementId,
                        "existing " + elementType.name() + " element id");
            }
        }
    }

    /**
     * N-1 semantic validation (PBI-09, SIM-400-005) against the target model's {@link ElementSummary}.
     * {@code BRANCH} covers both AC branches and two-winding transformers (both are {@code Branch} in
     * IIDM); {@code TRANSFORMER} only matches {@code transformerIds}. The element summary is resolved
     * once per request and shared across the contingency loop.
     */
    private void validateContingenciesAgainstModel(ModelRow model,
                                                   SimulationTaskType taskType,
                                                   JsonNode parameters) {
        if (taskType != SimulationTaskType.N1_SECURITY_ANALYSIS || parameters == null) {
            return;
        }
        JsonNode contingencies = parameters.get("contingencies");
        if (contingencies == null || contingencies.isNull() || !contingencies.isArray() || contingencies.isEmpty()) {
            return;
        }
        ElementSummary summary = resolveElementSummary(model);
        Set<String> branchIds = new HashSet<>(summary.branchIds());
        Set<String> transformerIds = new HashSet<>(summary.transformerIds());
        for (int i = 0; i < contingencies.size(); i++) {
            JsonNode item = contingencies.get(i);
            String contingencyId = item == null ? null : item.path("contingencyId").asText(null);
            String elementId = item == null ? null : item.path("elementId").asText(null);
            String elementTypeText = item == null ? null : item.path("elementType").asText(null);
            ContingencyElementType elementType;
            try {
                elementType = ContingencyElementType.valueOf(elementTypeText);
            } catch (RuntimeException e) {
                throw CoreSimulationException.invalidContingencySet(
                        "contingency elementType is invalid",
                        "parameters.contingencies[" + i + "].elementType", elementTypeText,
                        "BRANCH or TRANSFORMER", i, contingencyId);
            }
            boolean exists = switch (elementType) {
                case BRANCH -> elementId != null
                        && (branchIds.contains(elementId) || transformerIds.contains(elementId));
                case TRANSFORMER -> elementId != null && transformerIds.contains(elementId);
            };
            if (!exists) {
                String expected = elementType == ContingencyElementType.TRANSFORMER
                        ? "existing transformer element id"
                        : "existing branch or transformer element id";
                throw CoreSimulationException.invalidContingencySet(
                        "contingency element does not exist in the target model or has a mismatched elementType",
                        "parameters.contingencies[" + i + "].elementId", elementId, expected,
                        i, contingencyId);
            }
        }
    }

    private ElementSummary resolveElementSummary(ModelRow model) {
        ElementSummary summary = internalClient.cachedElementSummary(model.id(), model.sha256());
        if (summary == null) {
            ModelFormat format = model.format() == null ? ModelFormat.XIIDM : model.format();
            ModelValidationResponse validation = internalClient.validateModel(format.name(), model.objectKey(),
                    model.sha256());
            summary = validation == null ? null : validation.elementSummary();
            if (summary != null) {
                internalClient.cacheElementSummary(model.id(), model.sha256(), summary);
            }
        }
        if (summary == null) {
            summary = new ElementSummary(List.of(), List.of(), List.of(), List.of());
        }
        return summary;
    }

    public SimulationTaskPageResponse listTasks(UUID tenantId, int page, int size, String status, UUID modelId) {
        int safePage = Math.max(page, 0);
        int safeSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
        SimulationTaskStatus statusFilter = parseEnum(SimulationTaskStatus.class, status, "status");
        PageResult<TaskRow> result = repository.listTasks(tenantId, safePage, safeSize, statusFilter, modelId);
        List<SimulationTaskResponse> items = result.items().stream().map(TaskRow::toResponse).toList();
        return new SimulationTaskPageResponse(items, result.total(), safePage, safeSize);
    }

    /**
     * PBI-12 / AC-12-1 full task search: validates paging and timestamp filters strictly
     * ({@code 400 SIM-400-001}) and applies {@code status}/{@code taskType}/{@code modelId}/
     * {@code createdFrom}/{@code createdTo} filters inside a single tenant.
     */
    public SimulationTaskPageResponse listTasks(UUID tenantId, int page, int size, String status, UUID modelId,
                                                String taskType, String createdFrom, String createdTo) {
        if (page < 0) {
            throw CoreSimulationException.badRequest("page must be greater than or equal to 0", "page", page,
                    ">= 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw CoreSimulationException.badRequest("size must be between 1 and " + MAX_PAGE_SIZE, "size",
                    size, "1.." + MAX_PAGE_SIZE);
        }
        SimulationTaskStatus statusFilter = parseEnum(SimulationTaskStatus.class, status, "status");
        SimulationTaskType taskTypeFilter = parseEnum(SimulationTaskType.class, taskType, "taskType");
        Long from = parseInstantParam(createdFrom, "createdFrom");
        Long to = parseInstantParam(createdTo, "createdTo");
        if (from != null && to != null && from > to) {
            throw CoreSimulationException.badRequest("createdFrom must not be after createdTo", "createdFrom",
                    createdFrom, "<= createdTo (" + createdTo + ")");
        }
        PageResult<TaskRow> result = repository.listTasks(tenantId, page, size, statusFilter, modelId,
                taskTypeFilter, from, to);
        List<SimulationTaskResponse> items = result.items().stream().map(TaskRow::toResponse).toList();
        return new SimulationTaskPageResponse(items, result.total(), page, size);
    }

    private static Long parseInstantParam(String value, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value).toEpochMilli();
        } catch (RuntimeException e) {
            throw CoreSimulationException.badRequest(field + " is not a valid ISO-8601 UTC timestamp", field,
                    value, "ISO-8601 UTC timestamp");
        }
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
        long now = System.currentTimeMillis();
        SimulationTaskResponse cancelled = cancelActiveTask(task, null, now);
        return new CancelResponse(taskId.toString(), true, cancelled.status().name(),
                Instant.ofEpochMilli(now).toString());
    }

    /**
     * PBI-12 / AC-12-3..12-6 manual cancellation. Frozen evaluation order: P2 feature switch (501)
     * -> task existence (404) / tenant isolation (403, {@code SYS_ADMIN} may cancel any tenant)
     * -> terminal state conflict (409, state untouched) -> atomic CANCELLED transition, best-effort
     * internal cancel call for {@code RUNNING} tasks, WebSocket push and audit log.
     */
    public SimulationTaskResponse cancelTask(SecurityUser user, UUID taskId) {
        UUID actorTenantId = user == null ? null : tenantIdOf(user);
        UUID actorUserId = user == null ? null : userIdOf(user);
        if (!properties.isCancelEnabled()) {
            auditTask("SIMULATION_TASK_CANCEL", actorTenantId, actorUserId, taskId, "REJECTED",
                    SimulationErrorCode.FEATURE_NOT_AVAILABLE.getCode());
            throw CoreSimulationException.featureNotAvailable("cancelEnabled");
        }
        TaskRow task = requireTaskVisibleTo(user, taskId);
        return cancelActiveTask(task, actorUserId, System.currentTimeMillis());
    }

    private SimulationTaskResponse cancelActiveTask(TaskRow task, UUID actorUserId, long now) {
        if (isTerminalStatus(task.status())) {
            auditTask("SIMULATION_TASK_CANCEL", task.tenantId(), actorUserId, task.id(), "CONFLICT",
                    SimulationErrorCode.TASK_STATE_CONFLICT.getCode());
            throw CoreSimulationException.stateConflict(
                    "Simulation task is already in a terminal state",
                    Map.of("taskId", task.id().toString(),
                            "status", task.status() == null ? "UNKNOWN" : task.status().name()));
        }
        // AC-14-8: during full-outage degradation, accept cancel (202) without fabricating CANCELLED
        if (properties.isRateLimitEnabled() && internalClient.healthyReplicaCount() == 0) {
            recordOpsEvent("SIMULATION_TASK_CANCEL_DEGRADED", actorUserId, task.tenantId(), task.id().toString(),
                    "DEGRADED_ACCEPTED", SimulationErrorCode.SERVICE_UNAVAILABLE.getCode(), task.traceId(),
                    Map.of("status", task.status().name()));
            return task.toResponse();
        }
        TaskRow update = new TaskRow(task.id(), task.tenantId(), task.modelId(), task.modelSha256(), task.name(),
                task.taskType(), SimulationTaskStatus.CANCELLED, 100, task.parametersJson(), task.summaryJson(),
                null, task.resultSha256(), task.diagramSldKey(), task.diagramNadKey(),
                task.errorCode(), task.errorReason(), task.errorMessage(), task.errorRetryable(),
                task.engineJson(), task.traceId(), task.createdBy(), task.createdTime(), task.startedTime(),
                now, task.durationMs(), now, task.modelSourceType(), task.modelFormat());
        if (!repository.updateStatusMonotonic(update)) {
            auditTask("SIMULATION_TASK_CANCEL", task.tenantId(), actorUserId, task.id(), "CONFLICT",
                    SimulationErrorCode.TASK_STATE_CONFLICT.getCode());
            throw CoreSimulationException.stateConflict(
                    "Simulation task is already in a terminal state",
                    Map.of("taskId", task.id().toString(),
                            "status", task.status() == null ? "UNKNOWN" : task.status().name()));
        }
        releaseAdmission(task.id());
        if (task.status() == SimulationTaskStatus.RUNNING) {
            try {
                internalClient.cancelTask(task.id());
            } catch (RuntimeException e) {
                log.warn("Best-effort internal cancel failed for task {}: {}", task.id(), e.getMessage());
            }
        }
        String tenantId = task.tenantId() == null ? null : task.tenantId().toString();
        wsNotifier.notifyStatus(tenantId, task.id().toString(), SimulationTaskStatus.CANCELLED, 100,
                Instant.ofEpochMilli(now).toString(), null, update.traceId());
        auditTask("SIMULATION_TASK_CANCELLED", task.tenantId(), actorUserId, task.id(), "CANCELLED", null);
        return update.toResponse();
    }

    private static boolean isTerminalStatus(SimulationTaskStatus status) {
        return status == SimulationTaskStatus.SUCCEEDED || status == SimulationTaskStatus.FAILED
                || status == SimulationTaskStatus.TIMEOUT || status == SimulationTaskStatus.CANCELLED;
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

    /**
     * PBI-10 / AC-10-2 diagram retrieval. Frozen evaluation order:
     * P2 diagram switch (501) -> {@code type} enum check (400) -> task existence/tenant isolation
     * (404/403) -> terminal state (409) -> stored SVG availability (404).
     */
    public byte[] getTaskDiagram(SecurityUser user, UUID taskId, String rawType) {
        if (!properties.isDiagramEnabled()) {
            throw CoreSimulationException.featureNotAvailable("diagramEnabled");
        }
        DiagramType type = parseDiagramType(rawType);
        TaskRow task = requireTaskVisibleTo(user, taskId);
        log.debug("Diagram requested for task {} in status {} (type={})", task.id(), task.status(), type);
        return readDiagramBytes(task, type);
    }

    /**
     * Legacy tenant-scoped signature kept for Sprint 1 callers/tests; defaults to {@code SLD}.
     */
    public byte[] getTaskDiagram(UUID tenantId, UUID taskId) {
        if (!properties.isDiagramEnabled()) {
            throw CoreSimulationException.featureNotAvailable("diagramEnabled");
        }
        TaskRow task = requireTask(tenantId, taskId);
        log.debug("Diagram requested for task {} in status {}", task.id(), task.status());
        return readDiagramBytes(task, DiagramType.SLD);
    }

    /**
     * {@code SYS_ADMIN} may read any tenant's task; every other role is bound to its own tenant
     * (foreign tasks answer 403 SIM-403-002 without leaking existence, AC-10-2).
     */
    private TaskRow requireTaskVisibleTo(SecurityUser user, UUID taskId) {
        TaskRow task = repository.findTaskById(taskId)
                .orElseThrow(() -> CoreSimulationException.taskNotFound(taskId));
        if (user != null && user.getAuthority() == Authority.SYS_ADMIN) {
            return task;
        }
        UUID tenantId = user == null ? null : tenantIdOf(user);
        if (task.tenantId() == null || !task.tenantId().equals(tenantId)) {
            throw CoreSimulationException.forbiddenTenant();
        }
        return task;
    }

    private byte[] readDiagramBytes(TaskRow task, DiagramType type) {
        if (task.status() != SimulationTaskStatus.SUCCEEDED) {
            throw CoreSimulationException.stateConflict(
                    "Simulation diagram is not available in the current task state",
                    Map.of("taskId", task.id().toString(),
                            "status", task.status() == null ? "UNKNOWN" : task.status().name()));
        }
        // Convention path first (contract §8.1), then the diagram.objectKey recorded from result.json.
        String conventionKey = CoreSharedStorageService.diagramObjectKey(task.id().toString(), type);
        String recordedKey = type == DiagramType.NAD ? task.diagramNadKey() : task.diagramSldKey();
        Optional<byte[]> bytes = storageService.readDiagram(conventionKey);
        if (bytes.isEmpty() && recordedKey != null && !recordedKey.isBlank()
                && !recordedKey.equals(conventionKey)) {
            bytes = storageService.readDiagram(recordedKey);
        }
        return bytes.orElseThrow(() -> diagramNotFound(task.id(), type));
    }

    private static DiagramType parseDiagramType(String rawType) {
        if (rawType == null) {
            return DiagramType.SLD;
        }
        return switch (rawType) {
            case "SLD" -> DiagramType.SLD;
            case "NAD" -> DiagramType.NAD;
            default -> throw CoreSimulationException.badRequest(
                    "type is invalid", "type", rawType, "SLD or NAD");
        };
    }

    private static CoreSimulationException diagramNotFound(UUID taskId, DiagramType type) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("taskId", taskId.toString());
        details.put("type", type.name());
        return new CoreSimulationException(SimulationErrorCode.RESULT_NOT_FOUND,
                "Diagram is not available for this simulation task", details);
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
        } else if (newStatus == SimulationTaskStatus.TIMEOUT) {
            // PBI-12 late timeout report without an error payload still carries the frozen timeout error.
            errorCode = SimulationErrorCode.TASK_TIMEOUT.getCode();
            errorReason = "TIMEOUT";
            errorMessage = "Task timed out";
            errorRetryable = false;
        }
        int progressPercent = message.progressPercent();
        if (progressPercent < 100 && (newStatus == SimulationTaskStatus.TIMEOUT
                || newStatus == SimulationTaskStatus.CANCELLED)) {
            progressPercent = 100;
        }
        String engineJson = message.engine() != null
                ? JacksonUtil.writeValueAsString(message.engine()) : existing.engineJson();
        Long startedTime = message.startedAt() != null ? parseIso(message.startedAt()) : existing.startedTime();
        Long finishedTime = message.finishedAt() != null ? parseIso(message.finishedAt()) : existing.finishedTime();
        if (finishedTime == null && (newStatus == SimulationTaskStatus.TIMEOUT
                || newStatus == SimulationTaskStatus.CANCELLED)) {
            finishedTime = now;
        }
        Long durationMs = message.durationMs() != null ? message.durationMs() : existing.durationMs();
        String traceId = message.traceId() == null || message.traceId().isBlank()
                ? existing.traceId() : message.traceId();
        TaskRow update = new TaskRow(existing.id(), existing.tenantId(), existing.modelId(), existing.modelSha256(),
                existing.name(), existing.taskType(), newStatus, progressPercent,
                existing.parametersJson(), summaryJson, resultObjectKey, resultSha256, diagramSldKey,
                diagramNadKey, errorCode, errorReason, errorMessage, errorRetryable, engineJson, traceId,
                existing.createdBy(), existing.createdTime(), startedTime, finishedTime, durationMs, now,
                existing.modelSourceType(), existing.modelFormat());
        // BUG-SIM-0010: violation records must be committed 1:1 before the task becomes visible as
        // SUCCEEDED, otherwise clients polling /api/alarms right after the SUCCEEDED transition observe
        // a partial alarm set. Only non-terminal originals record (a replayed terminal message never does).
        if (newStatus == SimulationTaskStatus.SUCCEEDED && !isTerminalStatus(existing.status())) {
            triggerViolationHandling(existing, message);
        }
        if (!repository.updateStatusMonotonic(update)) {
            log.debug("Ignoring sim.task.res for task {} already in terminal state", taskId);
            return false;
        }
        if (isTerminalStatus(newStatus)) {
            releaseAdmission(taskId);
        }
        String tenantId = existing.tenantId() == null ? message.tenantId() : existing.tenantId().toString();
        wsNotifier.notifyStatus(tenantId, taskId.toString(), newStatus, progressPercent,
                Instant.ofEpochMilli(now).toString(), errorCode, traceId);
        return true;
    }

    /**
     * PBI-11: violation handling runs in both modes; {@link SimulationViolationStubService} emits the
     * Sprint 1 log stub when {@code simulation.alert-stub=true} and creates real platform alarms when
     * {@code false}. Any failure here is swallowed so the SUCCEEDED task is never affected.
     */
    private void triggerViolationHandling(TaskRow task, SimTaskResponseMessage message) {
        try {
            String resultJson = storageService.readResultText(task.id().toString());
            violationStubService.recordViolations(
                    task.tenantId() == null ? message.tenantId() : task.tenantId().toString(),
                    task.id().toString(),
                    task.modelId() == null ? null : task.modelId().toString(),
                    resultJson);
        } catch (RuntimeException e) {
            log.warn("Simulation violation handling skipped for task {}: {}", task.id(), e.getMessage());
        }
    }

    // --- PBI-12 60s timeout Saga fallback (AC-12-7 / AC-12-8) ---

    /**
     * Periodically times out {@code PENDING}/{@code RUNNING} tasks that exceeded
     * {@code simulation.task-timeout-seconds} (RUNNING gets a +2s grace window so
     * {@code simulation-service} can report first). No-op when {@code simulation.timeout-enabled=false}.
     */
    @Scheduled(fixedDelayString = "${sc.sim.timeout-sweep-ms:5000}")
    public int sweepTimedOutTasks() {
        if (!properties.isTimeoutEnabled()) {
            return 0;
        }
        long timeoutMs = properties.getTaskTimeoutSeconds() * 1000L;
        long now = System.currentTimeMillis();
        long pendingCutoff = now - timeoutMs;
        long runningCutoff = now - timeoutMs - 2000L;
        List<TaskRow> timedOut;
        try {
            timedOut = repository.listTimedOutActiveTasks(pendingCutoff, runningCutoff);
        } catch (RuntimeException e) {
            log.warn("Simulation timeout sweep failed: {}", e.getMessage());
            return 0;
        }
        if (timedOut == null || timedOut.isEmpty()) {
            return 0;
        }
        int swept = 0;
        for (TaskRow task : timedOut) {
            if (task == null || isTerminalStatus(task.status())) {
                continue;
            }
            TaskRow update = new TaskRow(task.id(), task.tenantId(), task.modelId(), task.modelSha256(), task.name(),
                    task.taskType(), SimulationTaskStatus.TIMEOUT, 100, task.parametersJson(), task.summaryJson(),
                    task.resultObjectKey(), task.resultSha256(), task.diagramSldKey(), task.diagramNadKey(),
                    SimulationErrorCode.TASK_TIMEOUT.getCode(), "TIMEOUT", "Task timed out", false,
                    task.engineJson(), task.traceId(), task.createdBy(), task.createdTime(), task.startedTime(),
                    now, task.durationMs(), now, task.modelSourceType(), task.modelFormat());
            if (!repository.updateStatusMonotonic(update)) {
                continue;
            }
            releaseAdmission(task.id());
            try {
                internalClient.cancelTask(task.id());
            } catch (RuntimeException e) {
                log.warn("Best-effort internal cancel failed for timed out task {}: {}", task.id(), e.getMessage());
            }
            String tenantId = task.tenantId() == null ? null : task.tenantId().toString();
            wsNotifier.notifyStatus(tenantId, task.id().toString(), SimulationTaskStatus.TIMEOUT, 100,
                    Instant.ofEpochMilli(now).toString(), SimulationErrorCode.TASK_TIMEOUT.getCode(),
                    update.traceId());
            auditTask("SIMULATION_TASK_TIMEOUT", task.tenantId(), null, task.id(), "TIMEOUT",
                    SimulationErrorCode.TASK_TIMEOUT.getCode());
            swept++;
        }
        return swept;
    }

    private static void auditTask(String event, UUID tenantId, UUID userId, UUID taskId, String outcome,
                                  String code) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("event", event);
        entry.put("tenantId", tenantId == null ? "" : tenantId.toString());
        entry.put("userId", userId == null ? "" : userId.toString());
        entry.put("taskId", taskId == null ? "" : taskId.toString());
        entry.put("outcome", outcome == null ? "" : outcome);
        if (code != null) {
            entry.put("code", code);
        }
        AUDIT_LOG.info(JacksonUtil.writeValueAsString(entry));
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
