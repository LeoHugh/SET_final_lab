// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sconnect.common.util.JacksonUtil;
import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.common.data.id.UserId;
import com.sconnect.server.common.data.security.Authority;
import com.sconnect.server.service.security.model.SecurityUser;
import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.dao.SimulationRepository;
import com.sconnect.server.simulation.dao.SimulationRepository.ModelRow;
import com.sconnect.server.simulation.dao.SimulationRepository.OutboxRow;
import com.sconnect.server.simulation.dao.SimulationRepository.PageResult;
import com.sconnect.server.simulation.dao.SimulationRepository.TaskRow;
import com.sconnect.server.simulation.kafka.CoreSimulationKafkaBridge;
import com.sconnect.server.simulation.model.CoreSimulationContracts.BuiltInCase;
import com.sconnect.server.simulation.model.CoreSimulationContracts.BuiltInCaseDescriptor;
import com.sconnect.server.simulation.model.CoreSimulationContracts.DiagramReference;
import com.sconnect.server.simulation.model.CoreSimulationContracts.DiagramType;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ElementSummary;
import com.sconnect.server.simulation.model.CoreSimulationContracts.EngineMetadata;
import com.sconnect.server.simulation.model.CoreSimulationContracts.Features;
import com.sconnect.server.simulation.model.CoreSimulationContracts.GridModelPageResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.GridModelResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ModelFormat;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ModelSourceType;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ModelValidationResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimTaskRequestMessage;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimTaskResponseMessage;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorCode;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorPayload;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationResult;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskStatus;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskStatusView;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskType;
import com.sconnect.server.simulation.model.CoreSimulationContracts.TaskResultReference;
import com.sconnect.server.simulation.model.CoreSimulationContracts.TaskResultSummary;
import com.sconnect.server.simulation.model.CoreSimulationException;
import com.sconnect.server.simulation.service.CoreSharedStorageService;
import com.sconnect.server.simulation.service.CoreSharedStorageService.StoredModel;
import com.sconnect.server.simulation.service.SimulationClusterAdmissionService;
import com.sconnect.server.simulation.service.SimulationClusterAdmissionService.AdmissionDecision;
import com.sconnect.server.simulation.service.SimulationClusterAdmissionService.Outcome;
import com.sconnect.server.simulation.service.SimulationInternalClient;
import com.sconnect.server.simulation.service.SimulationOrchestrationService;
import com.sconnect.server.simulation.service.SimulationParameterValidator;
import com.sconnect.server.simulation.service.SimulationViolationStubService;
import com.sconnect.server.simulation.service.SimulationWsNotifier;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 1:1 unit tests for {@link SimulationOrchestrationService}: built-in models, model registry,
 * P1..P6 task submission, the five Sprint 1 501 stubs (zero DB side effects), result lookup and the
 * {@code sim.task.res} state machine (violation stub on SUCCEEDED -> monotonic update -> WS push).
 */
class SimulationOrchestrationServiceTest {

    private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OTHER_TENANT_ID = UUID.fromString("99999999-9999-9999-9999-999999999999");
    private static final UUID USER_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID MODEL_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID TASK_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final String MODEL_SHA256 = "a".repeat(64);
    private static final long CREATED_TIME = 1_700_000_000_000L;
    private static final long UPDATED_TIME = 1_700_000_000_500L;

    private CoreSimulationProperties properties;
    private SimulationInternalClient internalClient;
    private CoreSharedStorageService storageService;
    private SimulationRepository repository;
    private SimulationParameterValidator validator;
    private SimulationViolationStubService violationStubService;
    private SimulationWsNotifier wsNotifier;
    private CoreSimulationKafkaBridge kafkaBridge;
    private SimulationOrchestrationService service;

    @BeforeEach
    void setUp() {
        properties = new CoreSimulationProperties();
        internalClient = mock(SimulationInternalClient.class);
        storageService = mock(CoreSharedStorageService.class);
        repository = mock(SimulationRepository.class);
        validator = new SimulationParameterValidator(properties);
        violationStubService = mock(SimulationViolationStubService.class);
        wsNotifier = mock(SimulationWsNotifier.class);
        kafkaBridge = mock(CoreSimulationKafkaBridge.class);
        service = new SimulationOrchestrationService(properties, internalClient, storageService, repository,
                validator, violationStubService, wsNotifier, kafkaBridge);
    }

    // --- fixtures & helpers ---

    private static ModelRow modelRow(UUID tenantId, boolean deleted) {
        return new ModelRow(MODEL_ID, tenantId, "IEEE 14 Bus", ModelSourceType.BUILT_IN, BuiltInCase.IEEE_14,
                ModelFormat.XIIDM, "simulation/models/" + tenantId + "/" + MODEL_ID + "/model.xiidm",
                MODEL_SHA256, 2048L, 14, 20, 5, deleted, USER_ID, CREATED_TIME);
    }

    private static ModelRow uploadModelRow(ModelFormat format) {
        String ext = switch (format) {
            case XIIDM -> "xiidm";
            case IEEE_CDF -> "cdf";
            case MATPOWER -> "m";
        };
        return new ModelRow(MODEL_ID, TENANT_ID, "Uploaded model", ModelSourceType.UPLOAD, null, format,
                "simulation/models/" + TENANT_ID + "/" + MODEL_ID + "/model." + ext,
                MODEL_SHA256, 4096L, 14, 20, 5, false, USER_ID, CREATED_TIME);
    }

    private static SecurityUser securityUser() {
        SecurityUser user = new SecurityUser(new UserId(USER_ID));
        user.setTenantId(TenantId.fromUUID(TENANT_ID));
        return user;
    }

    private static ElementSummary elementSummary() {
        return new ElementSummary(List.of("LOAD-1", "LOAD-2"), List.of("GEN-1"), List.of("LINE-1"),
                List.of("TR-1"));
    }

    private static TaskRow taskRow(UUID tenantId, SimulationTaskStatus status) {
        return new TaskRow(
                TASK_ID, tenantId, MODEL_ID, MODEL_SHA256, "Load flow run",
                SimulationTaskType.LOAD_FLOW, status, 40,
                "{\"mode\":\"AC\"}",
                null, null, null, null, null,
                null, null, null, null, null,
                "trace-orig", USER_ID, CREATED_TIME,
                null, null, null, UPDATED_TIME,
                ModelSourceType.BUILT_IN, ModelFormat.XIIDM);
    }

    private static TaskRow taskRowCreatedBy(UUID tenantId, UUID createdBy, SimulationTaskStatus status) {
        return new TaskRow(
                TASK_ID, tenantId, MODEL_ID, MODEL_SHA256, "Load flow run",
                SimulationTaskType.LOAD_FLOW, status, 40,
                "{\"mode\":\"AC\"}",
                null, null, null, null, null,
                null, null, null, null, null,
                "trace-orig", createdBy, CREATED_TIME,
                null, null, null, UPDATED_TIME,
                ModelSourceType.BUILT_IN, ModelFormat.XIIDM);
    }

    private static TaskRow taskRowWithResult(UUID tenantId, SimulationTaskStatus status,
                                             String resultSha256, String diagramSldKey) {
        return new TaskRow(
                TASK_ID, tenantId, MODEL_ID, MODEL_SHA256, "Load flow run",
                SimulationTaskType.LOAD_FLOW, status, 60,
                "{\"mode\":\"AC\"}", "{\"converged\":true}",
                "simulation/results/old/result.json", resultSha256,
                diagramSldKey, null,
                null, null, null, null, null,
                "trace-orig", USER_ID, CREATED_TIME,
                null, null, null, UPDATED_TIME,
                ModelSourceType.BUILT_IN, ModelFormat.XIIDM);
    }

    private static ObjectNode validBody() {
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.put("name", "Load flow run");
        body.put("taskType", "LOAD_FLOW");
        body.put("modelId", MODEL_ID.toString());
        ObjectNode parameters = body.putObject("parameters");
        parameters.put("mode", "AC");
        return body;
    }

    private static SimTaskResponseMessage responseMessage(String tenantId, String taskId,
                                                          SimulationTaskStatus status, int progressPercent,
                                                          TaskResultReference result,
                                                          SimulationErrorPayload error) {
        return new SimTaskResponseMessage("1.0", "msg-1", taskId, tenantId, "trace-abc", 1, status,
                progressPercent, "2026-12-23T00:00:02Z", null, null, null, null, result, error);
    }

    private static void assertCoreException(ThrowingCallable call, int httpStatus, SimulationErrorCode errorCode) {
        assertThatThrownBy(call).isInstanceOfSatisfying(CoreSimulationException.class, e -> {
            assertThat(e.getHttpStatus()).isEqualTo(httpStatus);
            assertThat(e.getSimulationErrorCode()).isEqualTo(errorCode);
            assertThat(e.getSimulationErrorCode().getCode()).isEqualTo(errorCode.getCode());
        });
    }

    private static void assertFeatureNotAvailable(ThrowingCallable call, String expectedField) {
        assertThatThrownBy(call).isInstanceOfSatisfying(CoreSimulationException.class, e -> {
            assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.FEATURE_NOT_AVAILABLE);
            assertThat(e.getSimulationErrorCode().getCode()).isEqualTo("SIM-501-001");
            assertThat(e.getHttpStatus()).isEqualTo(501);
            assertThat(e.getMessage()).contains("not available");
            assertThat(e.getDetails()).containsEntry("field", expectedField);
        });
    }

    private void assertNoWriteSideEffects() {
        verify(repository, never()).insertModel(any());
        verify(repository, never()).softDeleteModel(any(), any());
        verify(repository, never()).insertTaskWithOutbox(any(), any());
        verify(repository, never()).updateOutboxStatus(any(), anyString(), anyInt());
        verify(repository, never()).updateStatusMonotonic(any());
        verifyNoInteractions(kafkaBridge, wsNotifier, violationStubService, storageService);
    }

    // --- features & built-in cases ---

    @Test
    void featuresReflectCapabilitySwitches() {
        Features defaults = service.getFeatures();
        assertThat(defaults.customModelUpload()).isFalse();
        assertThat(defaults.loadFlow()).isTrue();
        assertThat(defaults.n1SecurityAnalysis()).isFalse();
        assertThat(defaults.diagram()).isFalse();
        assertThat(defaults.cancel()).isFalse();

        properties.setCustomModelEnabled(true);
        properties.setN1Enabled(true);
        properties.setDiagramEnabled(true);
        properties.setCancelEnabled(true);

        Features enabled = service.getFeatures();
        assertThat(enabled.customModelUpload()).isTrue();
        assertThat(enabled.loadFlow()).isTrue();
        assertThat(enabled.n1SecurityAnalysis()).isTrue();
        assertThat(enabled.diagram()).isTrue();
        assertThat(enabled.cancel()).isTrue();
    }

    @Test
    void listBuiltInCasesDelegatesToEngine() {
        BuiltInCaseDescriptor descriptor = new BuiltInCaseDescriptor(BuiltInCase.IEEE_14,
                "IEEE 14-Bus Test System", ModelFormat.XIIDM, 14, 20, 5, MODEL_SHA256, 2048L);
        when(internalClient.listBuiltIn()).thenReturn(List.of(descriptor));

        assertThat(service.listBuiltInCases()).containsExactly(descriptor);
        verify(internalClient).listBuiltIn();
    }

    @Test
    void getBuiltInXiidmUsesCanonicalCaseNameAndRejectsUnknownCase() {
        byte[] xiidm = "<network id=\"ieee14\"/>".getBytes(StandardCharsets.UTF_8);
        when(internalClient.fetchBuiltInXiidm("IEEE_14")).thenReturn(xiidm);

        assertThat(service.getBuiltInXiidm("IEEE_14")).isEqualTo(xiidm);
        verify(internalClient).fetchBuiltInXiidm("IEEE_14");

        assertCoreException(() -> service.getBuiltInXiidm("IEEE_99"), 404, SimulationErrorCode.MODEL_NOT_FOUND);
        assertCoreException(() -> service.getBuiltInXiidm("  "), 404, SimulationErrorCode.MODEL_NOT_FOUND);
        assertCoreException(() -> service.getBuiltInXiidm(null), 404, SimulationErrorCode.MODEL_NOT_FOUND);
        verify(internalClient, times(1)).fetchBuiltInXiidm(anyString());
    }

    // --- instantiate built-in ---

    @Test
    void instantiateBuiltInWritesXiidmToSharedStorageAndPersistsModel() {
        byte[] xiidm = "<network id=\"ieee14\"/>".getBytes(StandardCharsets.UTF_8);
        String sha = CoreSharedStorageService.sha256Hex(xiidm);
        BuiltInCaseDescriptor descriptor = new BuiltInCaseDescriptor(BuiltInCase.IEEE_14,
                "IEEE 14-Bus Test System", ModelFormat.XIIDM, 14, 20, 5, sha, xiidm.length);
        String objectKey = "simulation/models/" + TENANT_ID + "/generated/model.xiidm";
        when(internalClient.listBuiltIn()).thenReturn(List.of(descriptor));
        when(internalClient.fetchBuiltInXiidm("IEEE_14")).thenReturn(xiidm);
        when(storageService.writeModel(eq(TENANT_ID), any(UUID.class), eq(xiidm)))
                .thenReturn(new StoredModel(objectKey, sha, xiidm.length));

        GridModelResponse response = service.instantiateBuiltIn(TENANT_ID, USER_ID, "IEEE_14");

        UUID generatedId = UUID.fromString(response.id());
        assertThat(response.tenantId()).isEqualTo(TENANT_ID.toString());
        assertThat(response.name()).isEqualTo("IEEE 14-Bus Test System");
        assertThat(response.sourceType()).isEqualTo(ModelSourceType.BUILT_IN);
        assertThat(response.builtInCase()).isEqualTo(BuiltInCase.IEEE_14);
        assertThat(response.format()).isEqualTo(ModelFormat.XIIDM);
        assertThat(response.objectKey()).isEqualTo(objectKey);
        assertThat(response.sha256()).isEqualTo(sha);
        assertThat(response.sizeBytes()).isEqualTo(xiidm.length);
        assertThat(response.busCount()).isEqualTo(14);
        assertThat(response.branchCount()).isEqualTo(20);
        assertThat(response.generatorCount()).isEqualTo(5);
        assertThat(response.deleted()).isFalse();
        assertThat(response.createdAt()).isNotBlank();

        ArgumentCaptor<ModelRow> modelCaptor = ArgumentCaptor.forClass(ModelRow.class);
        verify(repository).insertModel(modelCaptor.capture());
        ModelRow persisted = modelCaptor.getValue();
        assertThat(persisted.id()).isEqualTo(generatedId);
        assertThat(persisted.tenantId()).isEqualTo(TENANT_ID);
        assertThat(persisted.sourceType()).isEqualTo(ModelSourceType.BUILT_IN);
        assertThat(persisted.builtInCase()).isEqualTo(BuiltInCase.IEEE_14);
        assertThat(persisted.format()).isEqualTo(ModelFormat.XIIDM);
        assertThat(persisted.objectKey()).isEqualTo(objectKey);
        assertThat(persisted.sha256()).isEqualTo(sha);
        assertThat(persisted.sizeBytes()).isEqualTo(xiidm.length);
        assertThat(persisted.deleted()).isFalse();
        assertThat(persisted.createdBy()).isEqualTo(USER_ID);
        assertThat(persisted.createdTime()).isGreaterThan(0L);

        verify(storageService).writeModel(eq(TENANT_ID), eq(generatedId), eq(xiidm));
    }

    @Test
    void instantiateBuiltInFallsBackToCaseCodeWhenDescriptorIsSparse() {
        byte[] xiidm = "<network/>".getBytes(StandardCharsets.UTF_8);
        String sha = CoreSharedStorageService.sha256Hex(xiidm);
        BuiltInCaseDescriptor sparse = new BuiltInCaseDescriptor(BuiltInCase.IEEE_14, null, null,
                14, 20, 5, null, xiidm.length);
        when(internalClient.listBuiltIn()).thenReturn(List.of(sparse));
        when(internalClient.fetchBuiltInXiidm("IEEE_14")).thenReturn(xiidm);
        when(storageService.writeModel(eq(TENANT_ID), any(UUID.class), eq(xiidm)))
                .thenReturn(new StoredModel("simulation/models/key/model.xiidm", sha, xiidm.length));

        GridModelResponse response = service.instantiateBuiltIn(TENANT_ID, USER_ID, "IEEE_14");

        assertThat(response.name()).isEqualTo("IEEE_14");
        assertThat(response.format()).isEqualTo(ModelFormat.XIIDM);
        assertThat(response.sha256()).isEqualTo(sha);
    }

    @Test
    void instantiateBuiltInRejectsSha256Mismatch() {
        byte[] xiidm = "<network/>".getBytes(StandardCharsets.UTF_8);
        BuiltInCaseDescriptor tampered = new BuiltInCaseDescriptor(BuiltInCase.IEEE_14, "IEEE 14",
                ModelFormat.XIIDM, 14, 20, 5, "0".repeat(64), xiidm.length);
        when(internalClient.listBuiltIn()).thenReturn(List.of(tampered));
        when(internalClient.fetchBuiltInXiidm("IEEE_14")).thenReturn(xiidm);

        assertCoreException(() -> service.instantiateBuiltIn(TENANT_ID, USER_ID, "IEEE_14"),
                400, SimulationErrorCode.INVALID_MODEL_FILE);
        verify(storageService, never()).writeModel(any(), any(), any());
        verify(repository, never()).insertModel(any());
    }

    @Test
    void instantiateBuiltInRejectsUnknownCaseAndMissingDescriptor() {
        assertCoreException(() -> service.instantiateBuiltIn(TENANT_ID, USER_ID, "IEEE_999"),
                404, SimulationErrorCode.MODEL_NOT_FOUND);
        verify(internalClient, never()).listBuiltIn();
        verify(internalClient, never()).fetchBuiltInXiidm(anyString());
        verify(storageService, never()).writeModel(any(), any(), any());
        verify(repository, never()).insertModel(any());

        when(internalClient.listBuiltIn()).thenReturn(List.of());
        assertCoreException(() -> service.instantiateBuiltIn(TENANT_ID, USER_ID, "IEEE_14"),
                404, SimulationErrorCode.MODEL_NOT_FOUND);
        verify(internalClient, never()).fetchBuiltInXiidm(anyString());
        verify(storageService, never()).writeModel(any(), any(), any());
        verify(repository, never()).insertModel(any());
    }

    // --- model registry ---

    @Test
    void listModelsClampsPageSizeAndValidatesFilters() {
        when(repository.listModels(eq(TENANT_ID), eq(0), eq(100), isNull(), isNull(), eq(true)))
                .thenReturn(new PageResult<>(List.of(modelRow(TENANT_ID, false)), 1L));

        GridModelPageResponse page = service.listModels(TENANT_ID, -1, 500, null, null, true);

        assertThat(page.page()).isEqualTo(0);
        assertThat(page.size()).isEqualTo(100);
        assertThat(page.total()).isEqualTo(1L);
        assertThat(page.items()).hasSize(1);
        GridModelResponse item = page.items().get(0);
        assertThat(item.id()).isEqualTo(MODEL_ID.toString());
        assertThat(item.tenantId()).isEqualTo(TENANT_ID.toString());
        assertThat(item.sourceType()).isEqualTo(ModelSourceType.BUILT_IN);
        assertThat(item.builtInCase()).isEqualTo(BuiltInCase.IEEE_14);
        assertThat(item.deleted()).isFalse();

        assertThatThrownBy(() -> service.listModels(TENANT_ID, 0, 20, "BOGUS", null, false))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT);
                    assertThat(e.getHttpStatus()).isEqualTo(400);
                    assertThat(e.getDetails()).containsEntry("field", "sourceType");
                });
        assertThatThrownBy(() -> service.listModels(TENANT_ID, 0, 20, null, "BOGUS", false))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT);
                    assertThat(e.getDetails()).containsEntry("field", "format");
                });
    }

    @Test
    void getModelHidesForeignTenantWith403AndMissingOrDeletedWith404() {
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(OTHER_TENANT_ID, false)));
        assertCoreException(() -> service.getModel(TENANT_ID, MODEL_ID), 403, SimulationErrorCode.TENANT_ACCESS_DENIED);

        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.empty());
        assertCoreException(() -> service.getModel(TENANT_ID, MODEL_ID), 404, SimulationErrorCode.MODEL_NOT_FOUND);

        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, true)));
        assertCoreException(() -> service.getModel(TENANT_ID, MODEL_ID), 404, SimulationErrorCode.MODEL_NOT_FOUND);

        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, false)));
        GridModelResponse response = service.getModel(TENANT_ID, MODEL_ID);
        assertThat(response.id()).isEqualTo(MODEL_ID.toString());
        assertThat(response.name()).isEqualTo("IEEE 14 Bus");
        assertThat(response.sha256()).isEqualTo(MODEL_SHA256);
    }

    @Test
    void deleteModelSoftDeletesVisibleModel() {
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, false)));

        service.deleteModel(TENANT_ID, MODEL_ID);

        verify(repository).softDeleteModel(MODEL_ID, TENANT_ID);
    }

    @Test
    void deleteModelRejectsForeignAndDeletedModels() {
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(OTHER_TENANT_ID, false)));
        assertCoreException(() -> service.deleteModel(TENANT_ID, MODEL_ID), 403, SimulationErrorCode.TENANT_ACCESS_DENIED);

        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, true)));
        assertCoreException(() -> service.deleteModel(TENANT_ID, MODEL_ID), 404, SimulationErrorCode.MODEL_NOT_FOUND);

        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.empty());
        assertCoreException(() -> service.deleteModel(TENANT_ID, MODEL_ID), 404, SimulationErrorCode.MODEL_NOT_FOUND);

        verify(repository, never()).softDeleteModel(any(), any());
    }

    // --- task submission P1..P6 ---

    @Test
    void submitTaskRejectsCrossTenantModelBeforeFeatureGates() {
        ObjectNode body = validBody();
        ((ObjectNode) body.get("parameters")).putArray("adjustments").addObject()
                .put("elementType", "LOAD")
                .put("elementId", "LOAD-1")
                .put("targetPMw", 10.0);
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(0L);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(OTHER_TENANT_ID, false)));

        assertCoreException(() -> service.submitTask(TENANT_ID, USER_ID, body, "trace-1"),
                403, SimulationErrorCode.TENANT_ACCESS_DENIED);

        verify(internalClient, never()).assertHealthy();
        verify(repository, never()).insertTaskWithOutbox(any(), any());
        verifyNoInteractions(kafkaBridge, wsNotifier, storageService, violationStubService);
    }

    @Test
    void submitTaskRejectsWhenTenantCapacityExceeded() {
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(12L);

        assertCoreException(() -> service.submitTask(TENANT_ID, USER_ID, validBody(), "trace-1"),
                429, SimulationErrorCode.CAPACITY_EXCEEDED);

        verify(repository, never()).findModelById(any());
        verify(internalClient, never()).assertHealthy();
        verifyNoInteractions(kafkaBridge, wsNotifier, storageService, violationStubService);
    }

    @Test
    void submitTaskRejectsWith503WhenEngineIsUnhealthy() {
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(0L);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, false)));
        doThrow(CoreSimulationException.serviceUnavailable()).when(internalClient).assertHealthy();

        assertCoreException(() -> service.submitTask(TENANT_ID, USER_ID, validBody(), "trace-1"),
                503, SimulationErrorCode.SERVICE_UNAVAILABLE);

        verify(repository, never()).insertTaskWithOutbox(any(), any());
        verifyNoInteractions(kafkaBridge, wsNotifier, storageService, violationStubService);
    }

    @Test
    void submitTaskPersistsPendingTaskOutboxAndPublishesRequest() {
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(0L);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, false)));
        when(kafkaBridge.publishTaskRequest(any())).thenReturn(true);
        ObjectNode body = validBody();
        body.put("name", "  Load flow run  ");

        SimulationTaskResponse response = service.submitTask(TENANT_ID, USER_ID, body, "trace-abc");

        UUID taskId = UUID.fromString(response.id());
        assertThat(response.tenantId()).isEqualTo(TENANT_ID.toString());
        assertThat(response.name()).isEqualTo("Load flow run");
        assertThat(response.taskType()).isEqualTo(SimulationTaskType.LOAD_FLOW);
        assertThat(response.status()).isEqualTo(SimulationTaskStatus.PENDING);
        assertThat(response.progressPercent()).isEqualTo(0);
        assertThat(response.modelId()).isEqualTo(MODEL_ID.toString());
        assertThat(response.modelSourceType()).isEqualTo(ModelSourceType.BUILT_IN);
        assertThat(response.modelFormat()).isEqualTo(ModelFormat.XIIDM);
        assertThat(response.modelSha256()).isEqualTo(MODEL_SHA256);
        assertThat(response.createdBy()).isEqualTo(USER_ID.toString());
        assertThat(response.traceId()).isEqualTo("trace-abc");
        assertThat(response.error()).isNull();
        assertThat(response.engine()).isNull();
        assertThat(response.parameters().get("mode").asText()).isEqualTo("AC");

        ArgumentCaptor<TaskRow> taskCaptor = ArgumentCaptor.forClass(TaskRow.class);
        ArgumentCaptor<OutboxRow> outboxCaptor = ArgumentCaptor.forClass(OutboxRow.class);
        verify(repository).insertTaskWithOutbox(taskCaptor.capture(), outboxCaptor.capture());

        TaskRow task = taskCaptor.getValue();
        assertThat(task.id()).isEqualTo(taskId);
        assertThat(task.tenantId()).isEqualTo(TENANT_ID);
        assertThat(task.modelId()).isEqualTo(MODEL_ID);
        assertThat(task.modelSha256()).isEqualTo(MODEL_SHA256);
        assertThat(task.name()).isEqualTo("Load flow run");
        assertThat(task.taskType()).isEqualTo(SimulationTaskType.LOAD_FLOW);
        assertThat(task.status()).isEqualTo(SimulationTaskStatus.PENDING);
        assertThat(task.progressPercent()).isEqualTo(0);
        assertThat(task.parametersJson()).contains("\"mode\":\"AC\"");
        assertThat(task.createdBy()).isEqualTo(USER_ID);
        assertThat(task.traceId()).isEqualTo("trace-abc");
        assertThat(task.modelSourceType()).isEqualTo(ModelSourceType.BUILT_IN);
        assertThat(task.modelFormat()).isEqualTo(ModelFormat.XIIDM);
        assertThat(task.resultObjectKey()).isNull();
        assertThat(task.errorCode()).isNull();

        OutboxRow outbox = outboxCaptor.getValue();
        assertThat(outbox.id()).isNotNull();
        assertThat(outbox.taskId()).isEqualTo(taskId);
        assertThat(outbox.topic()).isEqualTo("sim.task.req");
        assertThat(outbox.messageKey()).isEqualTo(taskId.toString());
        assertThat(outbox.status()).isEqualTo("PENDING");
        assertThat(outbox.attempt()).isEqualTo(0);
        JsonNode outboxPayload = JacksonUtil.toJsonNode(outbox.payloadJson());
        assertThat(outboxPayload.get("schemaVersion").asText()).isEqualTo("1.0");
        assertThat(outboxPayload.get("taskId").asText()).isEqualTo(taskId.toString());

        verify(repository).updateOutboxStatus(taskId, "SENT", 1);

        ArgumentCaptor<SimTaskRequestMessage> requestCaptor = ArgumentCaptor.forClass(SimTaskRequestMessage.class);
        verify(kafkaBridge).publishTaskRequest(requestCaptor.capture());
        SimTaskRequestMessage request = requestCaptor.getValue();
        assertThat(request.schemaVersion()).isEqualTo("1.0");
        assertThat(UUID.fromString(request.messageId())).isNotNull();
        assertThat(request.taskId()).isEqualTo(taskId.toString());
        assertThat(request.tenantId()).isEqualTo(TENANT_ID.toString());
        assertThat(request.requestedBy()).isEqualTo(USER_ID.toString());
        assertThat(request.traceId()).isEqualTo("trace-abc");
        assertThat(request.attempt()).isEqualTo(1);
        assertThat(Instant.parse(request.createdAt())).isNotNull();
        assertThat(request.taskType()).isEqualTo(SimulationTaskType.LOAD_FLOW);
        assertThat(request.parameters().get("mode").asText()).isEqualTo("AC");
        assertThat(request.model().modelId()).isEqualTo(MODEL_ID.toString());
        assertThat(request.model().sourceType()).isEqualTo(ModelSourceType.BUILT_IN);
        assertThat(request.model().format()).isEqualTo(ModelFormat.XIIDM);
        assertThat(request.model().builtInCase()).isEqualTo(BuiltInCase.IEEE_14);
        assertThat(request.model().objectKey()).isEqualTo(modelRow(TENANT_ID, false).objectKey());
        assertThat(request.model().sha256()).isEqualTo(MODEL_SHA256);
        assertThat(request.model().sizeBytes()).isEqualTo(2048L);

        verifyNoInteractions(wsNotifier, violationStubService);
    }

    @Test
    void submitTaskReturns503WhenKafkaPublishFails() {
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(0L);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, false)));
        when(kafkaBridge.publishTaskRequest(any())).thenReturn(false);

        assertCoreException(() -> service.submitTask(TENANT_ID, USER_ID, validBody(), "trace-1"),
                503, SimulationErrorCode.DEPENDENCY_UNAVAILABLE);

        ArgumentCaptor<TaskRow> taskCaptor = ArgumentCaptor.forClass(TaskRow.class);
        verify(repository).insertTaskWithOutbox(taskCaptor.capture(), any());
        verify(repository).updateOutboxStatus(taskCaptor.getValue().id(), "PENDING", 1);
        verifyNoInteractions(wsNotifier, violationStubService);
    }

    @Test
    void submitTaskSkipsPublishWhenKafkaDisabledAndGeneratesTraceId() {
        properties.getKafka().setEnabled(false);
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(0L);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, false)));

        SimulationTaskResponse response = service.submitTask(TENANT_ID, USER_ID, validBody(), null);

        assertThat(response.status()).isEqualTo(SimulationTaskStatus.PENDING);
        assertThat(UUID.fromString(response.traceId())).isNotNull();
        verify(repository).insertTaskWithOutbox(any(), any());
        verify(kafkaBridge, never()).publishTaskRequest(any());
        verify(repository, never()).updateOutboxStatus(any(), anyString(), anyInt());
        verifyNoInteractions(wsNotifier, violationStubService);
    }

    @Test
    void submitTaskRejectsMalformedBody() {
        ObjectNode missingModelId = validBody();
        missingModelId.remove("modelId");
        assertCoreException(() -> service.submitTask(TENANT_ID, USER_ID, missingModelId, "trace-1"),
                400, SimulationErrorCode.INVALID_ARGUMENT);

        assertCoreException(() -> service.submitTask(TENANT_ID, USER_ID, JsonNodeFactory.instance.arrayNode(), "trace-1"),
                400, SimulationErrorCode.INVALID_ARGUMENT);

        verifyNoInteractions(repository, internalClient, kafkaBridge, storageService, wsNotifier, violationStubService);
    }

    // --- upload model P2..P4 ---

    @Test
    void uploadModelReturns501WhenCustomModelDisabledEvenForMissingFile() {
        assertFeatureNotAvailable(() -> service.uploadModel(securityUser(), null, null), "customModelUpload");

        verifyNoInteractions(repository, internalClient, kafkaBridge, storageService, wsNotifier, violationStubService);
    }

    @Test
    void uploadModelAcceptsThreeWhitelistedFormatsAndPersistsUploadMetadata() {
        properties.setCustomModelEnabled(true);
        ElementSummary summary = elementSummary();
        String[][] cases = {
                {"case-xiidm.xiidm", "XIIDM", "xiidm"},
                {"case-cdf.cdf", "IEEE_CDF", "cdf"},
                {"case-matpower.m", "MATPOWER", "m"}
        };
        for (String[] testCase : cases) {
            String filename = testCase[0];
            String formatName = testCase[1];
            String extension = testCase[2];
            byte[] bytes = ("<network id=\"" + formatName + "\"/>").getBytes(StandardCharsets.UTF_8);
            String sha = CoreSharedStorageService.sha256Hex(bytes);
            when(storageService.writeModel(eq(TENANT_ID), any(UUID.class), eq(formatName), any(byte[].class)))
                    .thenAnswer(invocation -> {
                        UUID modelId = invocation.getArgument(1);
                        byte[] content = invocation.getArgument(3);
                        String key = CoreSharedStorageService.modelObjectKey(TENANT_ID, modelId, formatName);
                        return new StoredModel(key, CoreSharedStorageService.sha256Hex(content), content.length);
                    });
            when(internalClient.validateModel(eq(formatName), anyString(), eq(sha)))
                    .thenReturn(new ModelValidationResponse(14, 20, 5, summary));

            MockMultipartFile file = new MockMultipartFile("file", filename, "application/octet-stream", bytes);
            GridModelResponse response = service.uploadModel(securityUser(), file, null);

            assertThat(response.tenantId()).isEqualTo(TENANT_ID.toString());
            assertThat(response.name()).isEqualTo(filename.substring(0, filename.lastIndexOf('.')));
            assertThat(response.sourceType()).isEqualTo(ModelSourceType.UPLOAD);
            assertThat(response.builtInCase()).isNull();
            assertThat(response.format().name()).isEqualTo(formatName);
            assertThat(response.objectKey())
                    .startsWith("simulation/models/" + TENANT_ID + "/")
                    .endsWith("/model." + extension)
                    .doesNotContain("..");
            assertThat(response.sha256()).isEqualTo(sha).hasSize(64);
            assertThat(response.sizeBytes()).isEqualTo(bytes.length);
            assertThat(response.busCount()).isEqualTo(14);
            assertThat(response.branchCount()).isEqualTo(20);
            assertThat(response.generatorCount()).isEqualTo(5);
            assertThat(response.deleted()).isFalse();
            verify(internalClient).cacheElementSummary(UUID.fromString(response.id()), sha, summary);
        }

        ArgumentCaptor<ModelRow> modelCaptor = ArgumentCaptor.forClass(ModelRow.class);
        verify(repository, times(3)).insertModel(modelCaptor.capture());
        assertThat(modelCaptor.getAllValues()).allSatisfy(row -> {
            assertThat(row.sourceType()).isEqualTo(ModelSourceType.UPLOAD);
            assertThat(row.builtInCase()).isNull();
            assertThat(row.deleted()).isFalse();
            assertThat(row.createdBy()).isEqualTo(USER_ID);
            assertThat(row.createdTime()).isGreaterThan(0L);
        });
        verify(storageService, times(3)).writeModel(eq(TENANT_ID), any(UUID.class), anyString(), any(byte[].class));
    }

    @Test
    void uploadModelDerivesDefaultNameAndValidatesExplicitNameAndFilePresence() {
        properties.setCustomModelEnabled(true);
        byte[] bytes = "<network id=\"ok\"/>".getBytes(StandardCharsets.UTF_8);
        String sha = CoreSharedStorageService.sha256Hex(bytes);
        when(storageService.writeModel(eq(TENANT_ID), any(UUID.class), eq("XIIDM"), any(byte[].class)))
                .thenAnswer(invocation -> {
                    UUID modelId = invocation.getArgument(1);
                    byte[] content = invocation.getArgument(3);
                    String key = CoreSharedStorageService.modelObjectKey(TENANT_ID, modelId, "XIIDM");
                    return new StoredModel(key, CoreSharedStorageService.sha256Hex(content), content.length);
                });
        when(internalClient.validateModel(eq("XIIDM"), anyString(), eq(sha)))
                .thenReturn(new ModelValidationResponse(14, 20, 5, elementSummary()));

        String longFilename = "n".repeat(200) + ".xiidm";
        GridModelResponse derived = service.uploadModel(securityUser(),
                new MockMultipartFile("file", longFilename, "application/xml", bytes), null);
        assertThat(derived.name()).hasSize(128).isEqualTo("n".repeat(128));

        GridModelResponse explicit = service.uploadModel(securityUser(),
                new MockMultipartFile("file", "grid.xiidm", "application/xml", bytes), "  My Grid  ");
        assertThat(explicit.name()).isEqualTo("My Grid");

        MockMultipartFile file = new MockMultipartFile("file", "grid.xiidm", "application/xml", bytes);
        assertCoreException(() -> service.uploadModel(securityUser(), null, null),
                400, SimulationErrorCode.INVALID_ARGUMENT);
        assertThatThrownBy(() -> service.uploadModel(securityUser(), file, "   "))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT);
                    assertThat(e.getDetails()).containsEntry("field", "name");
                });
        assertCoreException(() -> service.uploadModel(securityUser(), file, "x".repeat(129)),
                400, SimulationErrorCode.INVALID_ARGUMENT);
        assertThatThrownBy(() -> service.uploadModel(securityUser(),
                new MockMultipartFile("file", "   ", "application/xml", bytes), null))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT);
                    assertThat(e.getDetails()).containsEntry("field", "file");
                });
    }

    @Test
    void uploadModelEnforcesP4PrecedenceAndRejectsUnsafeOrMalformedFilesWithoutSideEffects() throws Exception {
        properties.setCustomModelEnabled(true);

        MultipartFile hugeUnsupported = mock(MultipartFile.class);
        when(hugeUnsupported.getOriginalFilename()).thenReturn("huge.cgmes");
        when(hugeUnsupported.getSize()).thenReturn(25L * 1024L * 1024L);
        assertCoreException(() -> service.uploadModel(securityUser(), hugeUnsupported, null),
                400, SimulationErrorCode.UNSUPPORTED_MODEL_FORMAT);
        verify(hugeUnsupported, never()).getBytes();

        MultipartFile hugeXiidm = mock(MultipartFile.class);
        when(hugeXiidm.getOriginalFilename()).thenReturn("huge.xiidm");
        when(hugeXiidm.getSize()).thenReturn(20L * 1024L * 1024L + 1L);
        assertCoreException(() -> service.uploadModel(securityUser(), hugeXiidm, null),
                400, SimulationErrorCode.MODEL_FILE_TOO_LARGE);
        verify(hugeXiidm, never()).getBytes();

        for (String filename : List.of("model.mat", "model.cgmes", "model.ucte", "model.psse",
                "model.raw", "noextension", "model.xiidm.exe", "model.")) {
            MockMultipartFile file = new MockMultipartFile("file", filename, "application/octet-stream",
                    new byte[]{1, 2, 3});
            assertCoreException(() -> service.uploadModel(securityUser(), file, null),
                    400, SimulationErrorCode.UNSUPPORTED_MODEL_FORMAT);
        }

        for (String filename : List.of("../evil.xiidm", "dir/evil.xiidm", "dir\\evil.xiidm",
                "%2e%2e/evil.xiidm")) {
            MockMultipartFile file = new MockMultipartFile("file", filename, "application/xml",
                    "<network/>".getBytes(StandardCharsets.UTF_8));
            assertCoreException(() -> service.uploadModel(securityUser(), file, null),
                    400, SimulationErrorCode.INVALID_MODEL_FILE);
        }

        MockMultipartFile empty = new MockMultipartFile("file", "empty.xiidm", "application/xml", new byte[0]);
        assertCoreException(() -> service.uploadModel(securityUser(), empty, null),
                400, SimulationErrorCode.INVALID_MODEL_FILE);

        for (String payload : List.of(
                "<!DOCTYPE foo [<!ENTITY xxe SYSTEM \"http://127.0.0.1/x\">]><network/>",
                "<!ENTITY xxe SYSTEM \"file:///etc/passwd\"><network/>",
                "<network xmlns:xi=\"http://www.w3.org/2001/XInclude\"><xi:include href=\"file:///etc/passwd\"/></network>")) {
            MockMultipartFile file = new MockMultipartFile("file", "xxe.xiidm", "application/xml",
                    payload.getBytes(StandardCharsets.UTF_8));
            assertCoreException(() -> service.uploadModel(securityUser(), file, null),
                    400, SimulationErrorCode.INVALID_MODEL_FILE);
        }

        verifyNoInteractions(repository, internalClient, storageService);
    }

    @Test
    void uploadModelAllowsExact20MbBoundaryWithout004() throws Exception {
        properties.setCustomModelEnabled(true);
        byte[] bytes = "<network/>".getBytes(StandardCharsets.UTF_8);
        String sha = CoreSharedStorageService.sha256Hex(bytes);
        MultipartFile file = mock(MultipartFile.class);
        when(file.getOriginalFilename()).thenReturn("max.xiidm");
        when(file.getSize()).thenReturn(20971520L);
        when(file.getBytes()).thenReturn(bytes);
        when(storageService.writeModel(eq(TENANT_ID), any(UUID.class), eq("XIIDM"), any(byte[].class)))
                .thenAnswer(invocation -> new StoredModel(
                        CoreSharedStorageService.modelObjectKey(TENANT_ID, invocation.getArgument(1), "XIIDM"),
                        sha, bytes.length));
        when(internalClient.validateModel(eq("XIIDM"), anyString(), eq(sha)))
                .thenReturn(new ModelValidationResponse(1, 0, 0, elementSummary()));

        GridModelResponse response = service.uploadModel(securityUser(), file, null);

        assertThat(response.sourceType()).isEqualTo(ModelSourceType.UPLOAD);
        assertThat(response.sha256()).isEqualTo(sha);
    }

    @Test
    void uploadModelDeletesStoredObjectAndSkipsDbWhenValidationFails() {
        properties.setCustomModelEnabled(true);
        byte[] bytes = "<network/>".getBytes(StandardCharsets.UTF_8);
        String sha = CoreSharedStorageService.sha256Hex(bytes);
        when(storageService.writeModel(eq(TENANT_ID), any(UUID.class), eq("XIIDM"), any(byte[].class)))
                .thenAnswer(invocation -> new StoredModel(
                        CoreSharedStorageService.modelObjectKey(TENANT_ID, invocation.getArgument(1), "XIIDM"),
                        sha, bytes.length));
        when(internalClient.validateModel(eq("XIIDM"), anyString(), eq(sha)))
                .thenThrow(CoreSimulationException.invalidModelFile("Malformed topology", null));
        MockMultipartFile file = new MockMultipartFile("file", "broken.xiidm", "application/xml", bytes);

        assertCoreException(() -> service.uploadModel(securityUser(), file, null),
                400, SimulationErrorCode.INVALID_MODEL_FILE);

        verify(storageService).deleteObject(
                org.mockito.ArgumentMatchers.argThat(key -> key.startsWith("simulation/models/" + TENANT_ID + "/")
                        && key.endsWith("/model.xiidm")));
        verify(repository, never()).insertModel(any());
        verify(internalClient, never()).cacheElementSummary(any(), anyString(), any());
    }

    @Test
    void uploadModelCleansUpWhenSimulationServiceIsUnavailable() {
        properties.setCustomModelEnabled(true);
        byte[] bytes = "<network/>".getBytes(StandardCharsets.UTF_8);
        String sha = CoreSharedStorageService.sha256Hex(bytes);
        when(storageService.writeModel(eq(TENANT_ID), any(UUID.class), eq("XIIDM"), any(byte[].class)))
                .thenAnswer(invocation -> new StoredModel(
                        CoreSharedStorageService.modelObjectKey(TENANT_ID, invocation.getArgument(1), "XIIDM"),
                        sha, bytes.length));
        when(internalClient.validateModel(eq("XIIDM"), anyString(), eq(sha)))
                .thenThrow(CoreSimulationException.serviceUnavailable());
        MockMultipartFile file = new MockMultipartFile("file", "grid.xiidm", "application/xml", bytes);

        assertCoreException(() -> service.uploadModel(securityUser(), file, null),
                503, SimulationErrorCode.SERVICE_UNAVAILABLE);

        verify(storageService).deleteObject(anyString());
        verify(repository, never()).insertModel(any());
    }

    // --- five Sprint 1 501 stubs with zero DB side effects ---

    @Test
    void cancelTaskStubReturns501WithoutSideEffects() {
        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.PENDING)));

        assertFeatureNotAvailable(() -> service.cancelTask(TENANT_ID, TASK_ID), "cancelEnabled");

        verifyNoInteractions(internalClient, kafkaBridge, storageService, wsNotifier, violationStubService);
        verify(repository, never()).insertTaskWithOutbox(any(), any());
        verify(repository, never()).updateOutboxStatus(any(), anyString(), anyInt());
        verify(repository, never()).updateStatusMonotonic(any());
        verify(repository, never()).insertModel(any());
        verify(repository, never()).softDeleteModel(any(), any());
    }

    @Test
    void getTaskDiagramStubReturns501WithoutSideEffects() {
        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.SUCCEEDED)));

        assertFeatureNotAvailable(() -> service.getTaskDiagram(TENANT_ID, TASK_ID), "diagramEnabled");

        verifyNoInteractions(internalClient, kafkaBridge, storageService, wsNotifier, violationStubService);
        verify(repository, never()).insertTaskWithOutbox(any(), any());
        verify(repository, never()).updateOutboxStatus(any(), anyString(), anyInt());
        verify(repository, never()).updateStatusMonotonic(any());
        verify(repository, never()).insertModel(any());
        verify(repository, never()).softDeleteModel(any(), any());
    }

    @Test
    void submitN1TaskStubReturns501WithoutSideEffects() {
        ObjectNode body = validBody();
        body.put("taskType", "N1_SECURITY_ANALYSIS");
        ((ObjectNode) body.get("parameters")).putArray("contingencies").addObject()
                .put("contingencyId", "C-1")
                .put("elementId", "LINE-1")
                .put("elementType", "BRANCH");
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(0L);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, false)));

        assertFeatureNotAvailable(() -> service.submitTask(TENANT_ID, USER_ID, body, "trace-1"), "n1Enabled");

        verify(internalClient, never()).assertHealthy();
        verifyNoInteractions(kafkaBridge, storageService, wsNotifier, violationStubService);
        verify(repository, never()).insertTaskWithOutbox(any(), any());
        verify(repository, never()).updateOutboxStatus(any(), anyString(), anyInt());
        verify(repository, never()).updateStatusMonotonic(any());
        verify(repository, never()).insertModel(any());
        verify(repository, never()).softDeleteModel(any(), any());
    }

    @Test
    void submitAdjustmentsTaskStubReturns501WithoutSideEffects() {
        ObjectNode body = validBody();
        ((ObjectNode) body.get("parameters")).putArray("adjustments").addObject()
                .put("elementType", "LOAD")
                .put("elementId", "LOAD-1")
                .put("targetPMw", 10.0)
                .putNull("targetQMvar");
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(0L);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, false)));

        assertFeatureNotAvailable(() -> service.submitTask(TENANT_ID, USER_ID, body, "trace-1"), "adjustments");

        verify(internalClient, never()).assertHealthy();
        verifyNoInteractions(kafkaBridge, storageService, wsNotifier, violationStubService);
        verify(repository, never()).insertTaskWithOutbox(any(), any());
        verify(repository, never()).updateOutboxStatus(any(), anyString(), anyInt());
        verify(repository, never()).updateStatusMonotonic(any());
        verify(repository, never()).insertModel(any());
        verify(repository, never()).softDeleteModel(any(), any());
    }

    // --- UPLOAD model submission & adjustments semantic validation ---

    @Test
    void submitTaskPassesUploadModelMetadataToSimulationRequest() {
        properties.getKafka().setEnabled(true);
        ModelRow uploadModel = uploadModelRow(ModelFormat.MATPOWER);
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(0L);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(uploadModel));
        when(kafkaBridge.publishTaskRequest(any())).thenReturn(true);

        SimulationTaskResponse response = service.submitTask(TENANT_ID, USER_ID, validBody(), "trace-upload");

        assertThat(response.modelSourceType()).isEqualTo(ModelSourceType.UPLOAD);
        assertThat(response.modelFormat()).isEqualTo(ModelFormat.MATPOWER);
        assertThat(response.modelSha256()).isEqualTo(MODEL_SHA256);

        ArgumentCaptor<SimTaskRequestMessage> requestCaptor = ArgumentCaptor.forClass(SimTaskRequestMessage.class);
        verify(kafkaBridge).publishTaskRequest(requestCaptor.capture());
        SimTaskRequestMessage request = requestCaptor.getValue();
        assertThat(request.model().sourceType()).isEqualTo(ModelSourceType.UPLOAD);
        assertThat(request.model().format()).isEqualTo(ModelFormat.MATPOWER);
        assertThat(request.model().builtInCase()).isNull();
        assertThat(request.model().objectKey()).isEqualTo(uploadModel.objectKey());
        assertThat(request.model().sha256()).isEqualTo(MODEL_SHA256);
        assertThat(request.model().sizeBytes()).isEqualTo(4096L);
    }

    @Test
    void submitTaskValidatesAdjustmentsAgainstModelElementSummary() {
        properties.setAdjustmentsEnabled(true);
        ModelRow builtIn = modelRow(TENANT_ID, false);
        ElementSummary summary = elementSummary();
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(0L);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(builtIn));
        when(internalClient.cachedElementSummary(MODEL_ID, MODEL_SHA256)).thenReturn(null);
        when(internalClient.validateModel("XIIDM", builtIn.objectKey(), MODEL_SHA256))
                .thenReturn(new ModelValidationResponse(14, 20, 5, summary));
        when(kafkaBridge.publishTaskRequest(any())).thenReturn(true);
        ObjectNode body = validBody();
        ArrayNode adjustments = ((ObjectNode) body.get("parameters")).putArray("adjustments");
        adjustments.addObject().put("elementType", "LOAD").put("elementId", "LOAD-1")
                .put("targetPMw", 12.5).putNull("targetQMvar");
        adjustments.addObject().put("elementType", "GENERATOR").put("elementId", "GEN-1")
                .put("targetPMw", -5.0).put("targetQMvar", 2.0);

        SimulationTaskResponse response = service.submitTask(TENANT_ID, USER_ID, body, "trace-adj");

        assertThat(response.status()).isEqualTo(SimulationTaskStatus.PENDING);
        verify(internalClient).cacheElementSummary(MODEL_ID, MODEL_SHA256, summary);
        verify(internalClient).assertHealthy();
        ArgumentCaptor<SimTaskRequestMessage> requestCaptor = ArgumentCaptor.forClass(SimTaskRequestMessage.class);
        verify(kafkaBridge).publishTaskRequest(requestCaptor.capture());
        JsonNode requestAdjustments = requestCaptor.getValue().parameters().get("adjustments");
        assertThat(requestAdjustments).hasSize(2);
        assertThat(requestAdjustments.get(0).get("elementId").asText()).isEqualTo("LOAD-1");
        assertThat(requestAdjustments.get(0).get("targetQMvar").isNull()).isTrue();
        assertThat(requestAdjustments.get(1).get("elementId").asText()).isEqualTo("GEN-1");
        assertThat(requestAdjustments.get(1).get("elementType").asText()).isEqualTo("GENERATOR");
    }

    @Test
    void submitTaskUsesCachedElementSummaryWhenAvailable() {
        properties.setAdjustmentsEnabled(true);
        ModelRow builtIn = modelRow(TENANT_ID, false);
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(0L);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(builtIn));
        when(internalClient.cachedElementSummary(MODEL_ID, MODEL_SHA256)).thenReturn(elementSummary());
        when(kafkaBridge.publishTaskRequest(any())).thenReturn(true);
        ObjectNode body = validBody();
        ((ObjectNode) body.get("parameters")).putArray("adjustments").addObject()
                .put("elementType", "LOAD").put("elementId", "LOAD-2").put("targetPMw", 3.0);

        SimulationTaskResponse response = service.submitTask(TENANT_ID, USER_ID, body, "trace-cached");

        assertThat(response.status()).isEqualTo(SimulationTaskStatus.PENDING);
        verify(internalClient, never()).validateModel(anyString(), any(), anyString());
        verify(internalClient).assertHealthy();
    }

    @Test
    void submitTaskRejectsMissingOrMismatchedAdjustmentElementWithFieldDetails() {
        properties.setAdjustmentsEnabled(true);
        ModelRow builtIn = modelRow(TENANT_ID, false);
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(0L);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(builtIn));
        when(internalClient.cachedElementSummary(MODEL_ID, MODEL_SHA256)).thenReturn(elementSummary());

        ObjectNode missing = validBody();
        ((ObjectNode) missing.get("parameters")).putArray("adjustments").addObject()
                .put("elementType", "LOAD").put("elementId", "MISSING-LOAD").put("targetPMw", 1.0);
        assertThatThrownBy(() -> service.submitTask(TENANT_ID, USER_ID, missing, "trace-missing"))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT);
                    assertThat(e.getHttpStatus()).isEqualTo(400);
                    assertThat(e.getDetails())
                            .containsEntry("field", "parameters.adjustments[0].elementId");
                });

        ObjectNode mismatched = validBody();
        ((ObjectNode) mismatched.get("parameters")).putArray("adjustments").addObject()
                .put("elementType", "GENERATOR").put("elementId", "LOAD-1").put("targetPMw", 1.0);
        assertThatThrownBy(() -> service.submitTask(TENANT_ID, USER_ID, mismatched, "trace-mismatch"))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT);
                    assertThat(e.getHttpStatus()).isEqualTo(400);
                    assertThat(e.getDetails())
                            .containsEntry("field", "parameters.adjustments[0].elementId");
                });

        verify(internalClient, never()).assertHealthy();
        verify(repository, never()).insertTaskWithOutbox(any(), any());
    }

    @Test
    void submitTaskTreatsEmptyAdjustmentsAsNoAdjustments() {
        properties.setAdjustmentsEnabled(true);
        ModelRow builtIn = modelRow(TENANT_ID, false);
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(0L);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(builtIn));
        when(kafkaBridge.publishTaskRequest(any())).thenReturn(true);
        ObjectNode body = validBody();
        ((ObjectNode) body.get("parameters")).putArray("adjustments");

        SimulationTaskResponse response = service.submitTask(TENANT_ID, USER_ID, body, "trace-empty-adj");

        assertThat(response.status()).isEqualTo(SimulationTaskStatus.PENDING);
        verify(internalClient, never()).cachedElementSummary(any(), anyString());
        verify(internalClient, never()).validateModel(anyString(), any(), anyString());
        ArgumentCaptor<SimTaskRequestMessage> requestCaptor = ArgumentCaptor.forClass(SimTaskRequestMessage.class);
        verify(kafkaBridge).publishTaskRequest(requestCaptor.capture());
        assertThat(requestCaptor.getValue().parameters().has("adjustments")).isFalse();
    }

    // --- task reads & result lookup ---

    @Test
    void listTasksRejectsInvalidStatusAndClampsPaging() {
        assertThatThrownBy(() -> service.listTasks(TENANT_ID, 0, 20, "BOGUS", null))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT);
                    assertThat(e.getHttpStatus()).isEqualTo(400);
                    assertThat(e.getDetails()).containsEntry("field", "status");
                });

        when(repository.listTasks(eq(TENANT_ID), eq(0), eq(20), isNull(), isNull()))
                .thenReturn(new PageResult<>(List.of(taskRow(TENANT_ID, SimulationTaskStatus.PENDING)), 1L));
        when(repository.listTasks(eq(TENANT_ID), eq(5), eq(100), eq(SimulationTaskStatus.SUCCEEDED), eq(MODEL_ID)))
                .thenReturn(new PageResult<>(List.of(), 0L));

        var defaultPage = service.listTasks(TENANT_ID, -3, 0, null, null);
        assertThat(defaultPage.page()).isEqualTo(0);
        assertThat(defaultPage.size()).isEqualTo(20);
        assertThat(defaultPage.total()).isEqualTo(1L);
        assertThat(defaultPage.items()).hasSize(1);
        assertThat(defaultPage.items().get(0).id()).isEqualTo(TASK_ID.toString());
        assertThat(defaultPage.items().get(0).status()).isEqualTo(SimulationTaskStatus.PENDING);

        var clamped = service.listTasks(TENANT_ID, 5, 500, "SUCCEEDED", MODEL_ID);
        assertThat(clamped.page()).isEqualTo(5);
        assertThat(clamped.size()).isEqualTo(100);
        assertThat(clamped.total()).isEqualTo(0L);
        assertThat(clamped.items()).isEmpty();
    }

    @Test
    void getTaskAndStatusExposePersistedState() {
        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.RUNNING)));

        SimulationTaskResponse response = service.getTask(TENANT_ID, TASK_ID);
        assertThat(response.id()).isEqualTo(TASK_ID.toString());
        assertThat(response.status()).isEqualTo(SimulationTaskStatus.RUNNING);
        assertThat(response.progressPercent()).isEqualTo(40);
        assertThat(response.name()).isEqualTo("Load flow run");
        assertThat(response.result()).isNull();
        assertThat(response.error()).isNull();

        SimulationTaskStatusView view = service.getTaskStatus(TENANT_ID, TASK_ID);
        assertThat(view.taskId()).isEqualTo(TASK_ID.toString());
        assertThat(view.status()).isEqualTo(SimulationTaskStatus.RUNNING);
        assertThat(view.progressPercent()).isEqualTo(40);
        assertThat(view.updatedAt()).isEqualTo(Instant.ofEpochMilli(UPDATED_TIME).toString());
        assertThat(view.error()).isNull();
    }

    @Test
    void getTaskResultReturns409WhenTaskNotSucceeded() {
        for (SimulationTaskStatus status : List.of(SimulationTaskStatus.PENDING, SimulationTaskStatus.RUNNING,
                SimulationTaskStatus.FAILED, SimulationTaskStatus.TIMEOUT, SimulationTaskStatus.CANCELLED)) {
            when(repository.findTaskById(TASK_ID)).thenReturn(Optional.of(taskRow(TENANT_ID, status)));

            assertThatThrownBy(() -> service.getTaskResult(TENANT_ID, TASK_ID))
                    .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.TASK_STATE_CONFLICT);
                        assertThat(e.getSimulationErrorCode().getCode()).isEqualTo("SIM-409-001");
                        assertThat(e.getHttpStatus()).isEqualTo(409);
                        assertThat(e.getDetails())
                                .containsEntry("taskId", TASK_ID.toString())
                                .containsEntry("status", status.name());
                    });
        }
        verify(storageService, never()).readResult(anyString());
    }

    @Test
    void getTaskResultReturnsParsedResultWhenSucceeded() {
        when(repository.findTaskById(TASK_ID))
                .thenReturn(Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.SUCCEEDED)));
        ObjectNode loadFlow = JsonNodeFactory.instance.objectNode();
        loadFlow.put("converged", true);
        loadFlow.put("iterationCount", 4);
        SimulationResult expected = new SimulationResult("1.0", TASK_ID.toString(), SimulationTaskType.LOAD_FLOW,
                MODEL_ID.toString(), MODEL_SHA256, "2026-12-23T00:00:05Z",
                new EngineMetadata("7.5.0", "open-loadflow", "3.0.2", "25"), loadFlow, null, List.of(), null);
        when(storageService.readResult(TASK_ID.toString()))
                .thenReturn(JacksonUtil.writeValueAsString(expected).getBytes(StandardCharsets.UTF_8));

        SimulationResult actual = service.getTaskResult(TENANT_ID, TASK_ID);

        assertThat(actual.schemaVersion()).isEqualTo("1.0");
        assertThat(actual.taskId()).isEqualTo(TASK_ID.toString());
        assertThat(actual.taskType()).isEqualTo(SimulationTaskType.LOAD_FLOW);
        assertThat(actual.modelId()).isEqualTo(MODEL_ID.toString());
        assertThat(actual.modelSha256()).isEqualTo(MODEL_SHA256);
        assertThat(actual.generatedAt()).isEqualTo("2026-12-23T00:00:05Z");
        assertThat(actual.engine().solverName()).isEqualTo("open-loadflow");
        assertThat(actual.loadFlow().get("converged").asBoolean()).isTrue();
        assertThat(actual.loadFlow().get("iterationCount").asInt()).isEqualTo(4);
        assertThat(actual.violations()).isEmpty();
        assertThat(actual.diagram()).isNull();
    }

    @Test
    void getTaskResultPropagates404WhenResultFileIsMissing(@TempDir Path storageRoot) {
        CoreSharedStorageService realStorage = new CoreSharedStorageService(storageRoot);
        SimulationOrchestrationService realService = new SimulationOrchestrationService(properties, internalClient,
                realStorage, repository, validator, violationStubService, wsNotifier, kafkaBridge);
        when(repository.findTaskById(TASK_ID))
                .thenReturn(Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.SUCCEEDED)));

        assertCoreException(() -> realService.getTaskResult(TENANT_ID, TASK_ID),
                404, SimulationErrorCode.RESULT_NOT_FOUND);
        assertThat(storageRoot.resolve("simulation/results/" + TASK_ID + "/result.json")).doesNotExist();
    }

    @Test
    void getTaskResultReturns500WhenResultPayloadIsCorrupt() {
        when(repository.findTaskById(TASK_ID))
                .thenReturn(Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.SUCCEEDED)));
        when(storageService.readResult(TASK_ID.toString())).thenReturn("{broken".getBytes(StandardCharsets.UTF_8));

        assertCoreException(() -> service.getTaskResult(TENANT_ID, TASK_ID), 500, SimulationErrorCode.INTERNAL_ERROR);
    }

    @Test
    void getTaskResultHidesForeignAndUnknownTasks() {
        when(repository.findTaskById(TASK_ID))
                .thenReturn(Optional.of(taskRow(OTHER_TENANT_ID, SimulationTaskStatus.SUCCEEDED)));
        assertCoreException(() -> service.getTaskResult(TENANT_ID, TASK_ID),
                403, SimulationErrorCode.TENANT_ACCESS_DENIED);
        verify(storageService, never()).readResult(anyString());

        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.empty());
        assertCoreException(() -> service.getTaskResult(TENANT_ID, TASK_ID),
                404, SimulationErrorCode.TASK_NOT_FOUND);
        verify(storageService, never()).readResult(anyString());
    }

    // --- sim.task.res state machine ---

    @Test
    void handleTaskResponseAppliesSucceededUpdatePushesWsAndTriggersViolationStub() {
        when(repository.findTaskById(TASK_ID))
                .thenReturn(Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.RUNNING)));
        when(repository.updateStatusMonotonic(any())).thenReturn(true);
        String resultJson = "{\"schemaVersion\":\"1.0\",\"violations\":[]}";
        when(storageService.readResultText(TASK_ID.toString())).thenReturn(resultJson);

        String resultObjectKey = "simulation/results/" + TASK_ID + "/result.json";
        TaskResultReference reference = new TaskResultReference(resultObjectKey, "result-sha-256",
                new DiagramReference(DiagramType.NAD, "simulation/results/" + TASK_ID + "/diagram-nad.svg",
                        "diagram-sha-256"),
                new TaskResultSummary(true, 4, 272.39, 259.0, 13.39, 14, 20, 0, 0, 0));
        SimTaskResponseMessage message = new SimTaskResponseMessage("1.0", "msg-1", TASK_ID.toString(),
                TENANT_ID.toString(), "trace-abc", 1, SimulationTaskStatus.SUCCEEDED, 100,
                "2026-12-23T00:00:02Z", "2026-12-23T00:00:01Z", "2026-12-23T00:00:02Z", 1000L,
                new EngineMetadata("7.5.0", "open-loadflow", "3.0.2", "25"), reference, null);

        assertThat(service.handleTaskResponse(message)).isTrue();

        ArgumentCaptor<TaskRow> updateCaptor = ArgumentCaptor.forClass(TaskRow.class);
        verify(repository).updateStatusMonotonic(updateCaptor.capture());
        TaskRow updated = updateCaptor.getValue();
        assertThat(updated.id()).isEqualTo(TASK_ID);
        assertThat(updated.tenantId()).isEqualTo(TENANT_ID);
        assertThat(updated.modelId()).isEqualTo(MODEL_ID);
        assertThat(updated.modelSha256()).isEqualTo(MODEL_SHA256);
        assertThat(updated.name()).isEqualTo("Load flow run");
        assertThat(updated.taskType()).isEqualTo(SimulationTaskType.LOAD_FLOW);
        assertThat(updated.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        assertThat(updated.progressPercent()).isEqualTo(100);
        assertThat(updated.parametersJson()).isEqualTo("{\"mode\":\"AC\"}");
        assertThat(updated.resultObjectKey()).isEqualTo(resultObjectKey);
        assertThat(updated.resultSha256()).isEqualTo("result-sha-256");
        assertThat(updated.diagramSldKey()).isNull();
        assertThat(updated.diagramNadKey()).isEqualTo("simulation/results/" + TASK_ID + "/diagram-nad.svg");
        assertThat(updated.errorCode()).isNull();
        assertThat(updated.errorReason()).isNull();
        assertThat(updated.errorMessage()).isNull();
        assertThat(updated.errorRetryable()).isNull();
        assertThat(updated.engineJson()).contains("\"solverName\":\"open-loadflow\"");
        assertThat(updated.traceId()).isEqualTo("trace-abc");
        assertThat(updated.createdBy()).isEqualTo(USER_ID);
        assertThat(updated.createdTime()).isEqualTo(CREATED_TIME);
        assertThat(updated.startedTime()).isEqualTo(Instant.parse("2026-12-23T00:00:01Z").toEpochMilli());
        assertThat(updated.finishedTime()).isEqualTo(Instant.parse("2026-12-23T00:00:02Z").toEpochMilli());
        assertThat(updated.durationMs()).isEqualTo(1000L);
        assertThat(updated.updatedTime()).isGreaterThan(0L);
        assertThat(updated.modelSourceType()).isEqualTo(ModelSourceType.BUILT_IN);
        assertThat(updated.modelFormat()).isEqualTo(ModelFormat.XIIDM);

        JsonNode summary = JacksonUtil.toJsonNode(updated.summaryJson());
        assertThat(summary.get("resultObjectKey").asText()).isEqualTo(resultObjectKey);
        assertThat(summary.get("resultSha256").asText()).isEqualTo("result-sha-256");
        assertThat(summary.get("diagram").get("type").asText()).isEqualTo("NAD");
        assertThat(summary.get("summary").get("converged").asBoolean()).isTrue();
        assertThat(summary.get("summary").get("busCount").asInt()).isEqualTo(14);

        verify(wsNotifier).notifyStatus(TENANT_ID.toString(), TASK_ID.toString(), SimulationTaskStatus.SUCCEEDED,
                100, Instant.ofEpochMilli(updated.updatedTime()).toString(), null, "trace-abc");
        verify(storageService).readResultText(TASK_ID.toString());
        verify(violationStubService).recordViolations(TENANT_ID.toString(), TASK_ID.toString(),
                MODEL_ID.toString(), resultJson);
    }

    @Test
    void handleTaskResponseRecordsViolationsBeforeSucceededStatusBecomesVisible() {
        // BUG-SIM-0010: the 1:1 alarm records must be committed before the task can be observed as
        // SUCCEEDED, otherwise clients polling /api/alarms right after SUCCEEDED see a partial set.
        when(repository.findTaskById(TASK_ID))
                .thenReturn(Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.RUNNING)));
        when(repository.updateStatusMonotonic(any())).thenReturn(true);
        String resultJson = "{\"schemaVersion\":\"1.0\",\"violations\":[{\"violationId\":\"x\"}]}";
        when(storageService.readResultText(TASK_ID.toString())).thenReturn(resultJson);

        assertThat(service.handleTaskResponse(responseMessage(TENANT_ID.toString(), TASK_ID.toString(),
                SimulationTaskStatus.SUCCEEDED, 100, null, null))).isTrue();

        InOrder order = inOrder(violationStubService, repository, wsNotifier);
        order.verify(violationStubService).recordViolations(TENANT_ID.toString(), TASK_ID.toString(),
                MODEL_ID.toString(), resultJson);
        order.verify(repository).updateStatusMonotonic(any());
        order.verify(wsNotifier).notifyStatus(eq(TENANT_ID.toString()), eq(TASK_ID.toString()),
                eq(SimulationTaskStatus.SUCCEEDED), eq(100), anyString(), isNull(), eq("trace-abc"));
    }

    @Test
    void handleTaskResponsePersistsFailureErrorAndSkipsViolationStub() {
        when(repository.findTaskById(TASK_ID))
                .thenReturn(Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.RUNNING)));
        when(repository.updateStatusMonotonic(any())).thenReturn(true);
        SimulationErrorPayload error = new SimulationErrorPayload(SimulationErrorCode.LOAD_FLOW_NOT_CONVERGED,
                "Load flow did not converge", false, "NON_CONVERGED", Map.of("iterations", 30));
        SimTaskResponseMessage message = responseMessage(TENANT_ID.toString(), TASK_ID.toString(),
                SimulationTaskStatus.FAILED, 75, null, error);

        assertThat(service.handleTaskResponse(message)).isTrue();

        ArgumentCaptor<TaskRow> updateCaptor = ArgumentCaptor.forClass(TaskRow.class);
        verify(repository).updateStatusMonotonic(updateCaptor.capture());
        TaskRow updated = updateCaptor.getValue();
        assertThat(updated.status()).isEqualTo(SimulationTaskStatus.FAILED);
        assertThat(updated.progressPercent()).isEqualTo(75);
        assertThat(updated.errorCode()).isEqualTo("SIM-422-001");
        assertThat(updated.errorReason()).isEqualTo("NON_CONVERGED");
        assertThat(updated.errorMessage()).isEqualTo("Load flow did not converge");
        assertThat(updated.errorRetryable()).isFalse();
        assertThat(updated.traceId()).isEqualTo("trace-abc");
        assertThat(updated.summaryJson()).isNull();
        assertThat(updated.resultObjectKey()).isNull();
        assertThat(updated.engineJson()).isNull();
        assertThat(updated.startedTime()).isNull();
        assertThat(updated.finishedTime()).isNull();
        assertThat(updated.durationMs()).isNull();

        verify(wsNotifier).notifyStatus(TENANT_ID.toString(), TASK_ID.toString(), SimulationTaskStatus.FAILED,
                75, Instant.ofEpochMilli(updated.updatedTime()).toString(), "SIM-422-001", "trace-abc");
        verify(storageService, never()).readResultText(anyString());
        verifyNoInteractions(violationStubService);
    }

    @Test
    void handleTaskResponseDoesNotRegressTerminalTask() {
        when(repository.findTaskById(TASK_ID))
                .thenReturn(Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.SUCCEEDED)));
        when(repository.updateStatusMonotonic(any())).thenReturn(false);

        assertThat(service.handleTaskResponse(responseMessage(TENANT_ID.toString(), TASK_ID.toString(),
                SimulationTaskStatus.RUNNING, 80, null, null))).isFalse();
        assertThat(service.handleTaskResponse(responseMessage(TENANT_ID.toString(), TASK_ID.toString(),
                SimulationTaskStatus.SUCCEEDED, 100, null, null))).isFalse();

        ArgumentCaptor<TaskRow> updateCaptor = ArgumentCaptor.forClass(TaskRow.class);
        verify(repository, times(2)).updateStatusMonotonic(updateCaptor.capture());
        List<TaskRow> updates = updateCaptor.getAllValues();
        assertThat(updates.get(0).status()).isEqualTo(SimulationTaskStatus.RUNNING);
        assertThat(updates.get(0).progressPercent()).isEqualTo(80);
        assertThat(updates.get(1).status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        assertThat(updates.get(1).progressPercent()).isEqualTo(100);

        verifyNoInteractions(wsNotifier, violationStubService, storageService);
    }

    @Test
    void handleTaskResponseIgnoresInvalidOrMismatchedMessages() {
        assertThat(service.handleTaskResponse((SimTaskResponseMessage) null)).isFalse();
        assertThat(service.handleTaskResponse((String) null)).isFalse();
        assertThat(service.handleTaskResponse("   ")).isFalse();
        assertThat(service.handleTaskResponse("{broken")).isFalse();
        assertThat(service.handleTaskResponse(responseMessage(TENANT_ID.toString(), "not-a-uuid",
                SimulationTaskStatus.RUNNING, 10, null, null))).isFalse();
        verifyNoInteractions(repository);

        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.empty());
        assertThat(service.handleTaskResponse(responseMessage(TENANT_ID.toString(), TASK_ID.toString(),
                SimulationTaskStatus.RUNNING, 10, null, null))).isFalse();

        when(repository.findTaskById(TASK_ID))
                .thenReturn(Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.RUNNING)));
        assertThat(service.handleTaskResponse(responseMessage(OTHER_TENANT_ID.toString(), TASK_ID.toString(),
                SimulationTaskStatus.SUCCEEDED, 100, null, null))).isFalse();

        verify(repository, never()).updateStatusMonotonic(any());
        verifyNoInteractions(wsNotifier, violationStubService, storageService);
    }

    @Test
    void handleTaskResponseDelegatesToViolationServiceEvenWhenAlertStubDisabled() {
        // PBI-11: alert-stub=false switches the sink to platform Alarm creation, so the SUCCEEDED
        // path must still hand the result payload to the violation service.
        properties.setAlertStub(false);
        when(repository.findTaskById(TASK_ID))
                .thenReturn(Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.RUNNING)));
        when(repository.updateStatusMonotonic(any())).thenReturn(true);
        String resultJson = "{\"schemaVersion\":\"1.0\",\"violations\":[]}";
        when(storageService.readResultText(TASK_ID.toString())).thenReturn(resultJson);

        assertThat(service.handleTaskResponse(responseMessage(TENANT_ID.toString(), TASK_ID.toString(),
                SimulationTaskStatus.SUCCEEDED, 100, null, null))).isTrue();

        ArgumentCaptor<TaskRow> updateCaptor = ArgumentCaptor.forClass(TaskRow.class);
        verify(repository).updateStatusMonotonic(updateCaptor.capture());
        verify(wsNotifier).notifyStatus(TENANT_ID.toString(), TASK_ID.toString(), SimulationTaskStatus.SUCCEEDED,
                100, Instant.ofEpochMilli(updateCaptor.getValue().updatedTime()).toString(), null, "trace-abc");
        verify(storageService).readResultText(TASK_ID.toString());
        verify(violationStubService).recordViolations(TENANT_ID.toString(), TASK_ID.toString(),
                MODEL_ID.toString(), resultJson);
    }

    @Test
    void handleTaskResponseKeepsSucceededWhenViolationServiceFails() {
        // AC-11-5: a failing alarm linkage never changes the SUCCEEDED task state.
        when(repository.findTaskById(TASK_ID))
                .thenReturn(Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.RUNNING)));
        when(repository.updateStatusMonotonic(any())).thenReturn(true);
        when(storageService.readResultText(TASK_ID.toString())).thenReturn("{\"violations\":[]}");
        doThrow(new RuntimeException("alarm template disabled"))
                .when(violationStubService).recordViolations(anyString(), anyString(), anyString(), anyString());

        assertThat(service.handleTaskResponse(responseMessage(TENANT_ID.toString(), TASK_ID.toString(),
                SimulationTaskStatus.SUCCEEDED, 100, null, null))).isTrue();

        verify(wsNotifier).notifyStatus(eq(TENANT_ID.toString()), eq(TASK_ID.toString()),
                eq(SimulationTaskStatus.SUCCEEDED), eq(100), anyString(), isNull(), eq("trace-abc"));
    }

    @Test
    void handleTaskResponseSwallowsViolationStubReadFailure() {
        when(repository.findTaskById(TASK_ID))
                .thenReturn(Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.RUNNING)));
        when(repository.updateStatusMonotonic(any())).thenReturn(true);
        when(storageService.readResultText(TASK_ID.toString()))
                .thenThrow(CoreSimulationException.resultNotFound(TASK_ID));

        assertThat(service.handleTaskResponse(responseMessage(TENANT_ID.toString(), TASK_ID.toString(),
                SimulationTaskStatus.SUCCEEDED, 100, null, null))).isTrue();

        verify(wsNotifier).notifyStatus(eq(TENANT_ID.toString()), eq(TASK_ID.toString()),
                eq(SimulationTaskStatus.SUCCEEDED), eq(100), anyString(), isNull(), eq("trace-abc"));
        verifyNoInteractions(violationStubService);
    }

    @Test
    void handleTaskResponseKeepsExistingResultShaAndUpdatesSldDiagram() {
        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.of(
                taskRowWithResult(TENANT_ID, SimulationTaskStatus.RUNNING, "existing-sha",
                        "simulation/results/old/diagram-sld.svg")));
        when(repository.updateStatusMonotonic(any())).thenReturn(true);
        TaskResultReference reference = new TaskResultReference("simulation/results/new/result.json", null,
                new DiagramReference(DiagramType.SLD, "simulation/results/new/diagram-sld.svg", null), null);
        SimTaskResponseMessage message = responseMessage(TENANT_ID.toString(), TASK_ID.toString(),
                SimulationTaskStatus.SUCCEEDED, 100, reference, null);

        assertThat(service.handleTaskResponse(message)).isTrue();

        ArgumentCaptor<TaskRow> updateCaptor = ArgumentCaptor.forClass(TaskRow.class);
        verify(repository).updateStatusMonotonic(updateCaptor.capture());
        TaskRow updated = updateCaptor.getValue();
        assertThat(updated.resultObjectKey()).isEqualTo("simulation/results/new/result.json");
        assertThat(updated.resultSha256()).isEqualTo("existing-sha");
        assertThat(updated.diagramSldKey()).isEqualTo("simulation/results/new/diagram-sld.svg");
        assertThat(updated.diagramNadKey()).isNull();
        assertThat(updated.summaryJson()).contains("simulation/results/new/result.json");
    }

    // --- PBI-09 N-1 security analysis orchestration ---

    private static TaskRow n1TaskRow(UUID tenantId, SimulationTaskStatus status) {
        return new TaskRow(
                TASK_ID, tenantId, MODEL_ID, MODEL_SHA256, "N-1 contingency run",
                SimulationTaskType.N1_SECURITY_ANALYSIS, status, 50,
                "{\"contingencies\":[]}",
                null, null, null, null, null,
                null, null, null, null, null,
                "trace-n1", USER_ID, CREATED_TIME,
                null, null, null, UPDATED_TIME,
                ModelSourceType.BUILT_IN, ModelFormat.XIIDM);
    }

    @Test
    void submitN1TaskSucceedsWhenEnabledAndContingenciesMatchModel() {
        properties.setN1Enabled(true);
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(0L);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, false)));
        when(internalClient.cachedElementSummary(MODEL_ID, MODEL_SHA256)).thenReturn(elementSummary());
        when(kafkaBridge.publishTaskRequest(any())).thenReturn(true);

        ObjectNode body = validBody();
        body.put("taskType", "N1_SECURITY_ANALYSIS");
        ArrayNode contingencies = ((ObjectNode) body.get("parameters")).putArray("contingencies");
        contingencies.addObject()
                .put("contingencyId", "C-1").put("elementId", "LINE-1").put("elementType", "BRANCH");
        contingencies.addObject()
                .put("contingencyId", "C-2").put("elementId", "TR-1").put("elementType", "BRANCH");
        contingencies.addObject()
                .put("contingencyId", "C-3").put("elementId", "TR-1").put("elementType", "TRANSFORMER");

        SimulationTaskResponse response = service.submitTask(TENANT_ID, USER_ID, body, "trace-n1");

        assertThat(response.status()).isEqualTo(SimulationTaskStatus.PENDING);
        assertThat(response.taskType()).isEqualTo(SimulationTaskType.N1_SECURITY_ANALYSIS);
        assertThat(response.progressPercent()).isEqualTo(0);
        assertThat(response.parameters().get("contingencies")).hasSize(3);

        ArgumentCaptor<SimTaskRequestMessage> requestCaptor = ArgumentCaptor.forClass(SimTaskRequestMessage.class);
        verify(kafkaBridge).publishTaskRequest(requestCaptor.capture());
        SimTaskRequestMessage request = requestCaptor.getValue();
        assertThat(request.taskType()).isEqualTo(SimulationTaskType.N1_SECURITY_ANALYSIS);
        JsonNode sentContingencies = request.parameters().get("contingencies");
        assertThat(sentContingencies).hasSize(3);
        assertThat(sentContingencies.get(0).get("contingencyId").asText()).isEqualTo("C-1");
        assertThat(sentContingencies.get(0).get("elementId").asText()).isEqualTo("LINE-1");
        assertThat(sentContingencies.get(0).get("elementType").asText()).isEqualTo("BRANCH");
        assertThat(sentContingencies.get(1).get("elementId").asText()).isEqualTo("TR-1");
        assertThat(sentContingencies.get(1).get("elementType").asText()).isEqualTo("BRANCH");
        assertThat(sentContingencies.get(2).get("contingencyId").asText()).isEqualTo("C-3");
        assertThat(sentContingencies.get(2).get("elementId").asText()).isEqualTo("TR-1");
        assertThat(sentContingencies.get(2).get("elementType").asText()).isEqualTo("TRANSFORMER");

        verify(repository).insertTaskWithOutbox(any(), any());
        verify(repository).updateOutboxStatus(any(), eq("SENT"), eq(1));
        verify(internalClient).assertHealthy();
    }

    @Test
    void submitN1TaskRejectsUnknownElementOrTransformerMismatchWithoutSideEffects() {
        properties.setN1Enabled(true);
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(0L);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, false)));
        when(internalClient.cachedElementSummary(MODEL_ID, MODEL_SHA256)).thenReturn(elementSummary());

        ObjectNode unknown = validBody();
        unknown.put("taskType", "N1_SECURITY_ANALYSIS");
        ((ObjectNode) unknown.get("parameters")).putArray("contingencies").addObject()
                .put("contingencyId", "C-BAD")
                .put("elementId", "MISSING-LINE")
                .put("elementType", "BRANCH");
        assertThatThrownBy(() -> service.submitTask(TENANT_ID, USER_ID, unknown, "trace-n1-bad"))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_CONTINGENCY_SET);
                    assertThat(e.getSimulationErrorCode().getCode()).isEqualTo("SIM-400-005");
                    assertThat(e.getHttpStatus()).isEqualTo(400);
                    assertThat(e.getDetails())
                            .containsEntry("field", "parameters.contingencies[0].elementId")
                            .containsEntry("index", 0)
                            .containsEntry("contingencyId", "C-BAD");
                });

        ObjectNode mismatched = validBody();
        mismatched.put("taskType", "N1_SECURITY_ANALYSIS");
        ((ObjectNode) mismatched.get("parameters")).putArray("contingencies").addObject()
                .put("contingencyId", "C-MISMATCH")
                .put("elementId", "LINE-1")
                .put("elementType", "TRANSFORMER");
        assertThatThrownBy(() -> service.submitTask(TENANT_ID, USER_ID, mismatched, "trace-n1-mismatch"))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_CONTINGENCY_SET);
                    assertThat(e.getSimulationErrorCode().getCode()).isEqualTo("SIM-400-005");
                    assertThat(e.getHttpStatus()).isEqualTo(400);
                    assertThat(e.getDetails())
                            .containsEntry("field", "parameters.contingencies[0].elementId")
                            .containsEntry("index", 0)
                            .containsEntry("contingencyId", "C-MISMATCH");
                });

        verify(repository, never()).insertTaskWithOutbox(any(), any());
        verify(repository, never()).updateOutboxStatus(any(), anyString(), anyInt());
        verify(internalClient, never()).assertHealthy();
        verifyNoInteractions(kafkaBridge, wsNotifier, storageService, violationStubService);
    }

    @Test
    void submitN1TaskReturns501WhenFeatureDisabled() {
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(0L);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, false)));

        ObjectNode body = validBody();
        body.put("taskType", "N1_SECURITY_ANALYSIS");
        ((ObjectNode) body.get("parameters")).putArray("contingencies").addObject()
                .put("contingencyId", "C-1")
                .put("elementId", "LINE-1")
                .put("elementType", "BRANCH");

        assertFeatureNotAvailable(() -> service.submitTask(TENANT_ID, USER_ID, body, "trace-n1-off"), "n1Enabled");

        verify(repository, never()).insertTaskWithOutbox(any(), any());
        verify(repository, never()).updateOutboxStatus(any(), anyString(), anyInt());
        verify(internalClient, never()).assertHealthy();
        verifyNoInteractions(kafkaBridge, wsNotifier, storageService, violationStubService);
    }

    @Test
    void handleN1TaskResponseAppliesContingencySummaryAndSucceeds() {
        when(repository.findTaskById(TASK_ID))
                .thenReturn(Optional.of(n1TaskRow(TENANT_ID, SimulationTaskStatus.RUNNING)));
        when(repository.updateStatusMonotonic(any())).thenReturn(true);
        String resultJson = "{\"schemaVersion\":\"1.0\",\"violations\":[]}";
        when(storageService.readResultText(TASK_ID.toString())).thenReturn(resultJson);
        String resultObjectKey = "simulation/results/" + TASK_ID + "/result.json";
        TaskResultReference reference = new TaskResultReference(resultObjectKey, "result-sha-256", null,
                new TaskResultSummary(true, 4, 272.39, 259.0, 13.39, 14, 20, 3, 5, 1));
        SimTaskResponseMessage message = responseMessage(TENANT_ID.toString(), TASK_ID.toString(),
                SimulationTaskStatus.SUCCEEDED, 100, reference, null);

        assertThat(service.handleTaskResponse(message)).isTrue();

        ArgumentCaptor<TaskRow> updateCaptor = ArgumentCaptor.forClass(TaskRow.class);
        verify(repository).updateStatusMonotonic(updateCaptor.capture());
        TaskRow updated = updateCaptor.getValue();
        assertThat(updated.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        assertThat(updated.taskType()).isEqualTo(SimulationTaskType.N1_SECURITY_ANALYSIS);
        assertThat(updated.progressPercent()).isEqualTo(100);
        assertThat(updated.resultObjectKey()).isEqualTo(resultObjectKey);
        assertThat(updated.resultSha256()).isEqualTo("result-sha-256");

        JsonNode summary = JacksonUtil.toJsonNode(updated.summaryJson());
        assertThat(summary.get("resultObjectKey").asText()).isEqualTo(resultObjectKey);
        assertThat(summary.get("summary").get("contingencyCount").asInt()).isEqualTo(5);
        assertThat(summary.get("summary").get("failedContingencyCount").asInt()).isEqualTo(1);
        assertThat(summary.get("summary").get("violationCount").asInt()).isEqualTo(3);

        verify(wsNotifier).notifyStatus(TENANT_ID.toString(), TASK_ID.toString(), SimulationTaskStatus.SUCCEEDED,
                100, Instant.ofEpochMilli(updated.updatedTime()).toString(), null, "trace-abc");
        verify(storageService).readResultText(TASK_ID.toString());
        verify(violationStubService).recordViolations(TENANT_ID.toString(), TASK_ID.toString(),
                MODEL_ID.toString(), resultJson);
    }

    // --- PBI-10 SLD/NAD diagram retrieval (AC-10-1 / AC-10-2 / AC-10-9) ---

    private static final String SLD_KEY = "simulation/results/" + TASK_ID + "/diagram-sld.svg";
    private static final String NAD_KEY = "simulation/results/" + TASK_ID + "/diagram-nad.svg";
    private static final byte[] SLD_SVG = "<svg xmlns=\"http://www.w3.org/2000/svg\"><text>Bus 1</text></svg>"
            .getBytes(StandardCharsets.UTF_8);
    private static final byte[] NAD_SVG = "<svg xmlns=\"http://www.w3.org/2000/svg\"><text>North</text></svg>"
            .getBytes(StandardCharsets.UTF_8);

    private static SecurityUser userWithAuthority(Authority authority, UUID tenantId) {
        SecurityUser user = new SecurityUser(new UserId(USER_ID));
        user.setTenantId(TenantId.fromUUID(tenantId));
        user.setAuthority(authority);
        return user;
    }

    private static SecurityUser engineerUser() {
        return userWithAuthority(Authority.SIMULATION_ENGINEER, TENANT_ID);
    }

    private static TaskRow taskRowWithDiagrams(UUID tenantId, SimulationTaskStatus status,
                                               String sldKey, String nadKey) {
        return new TaskRow(
                TASK_ID, tenantId, MODEL_ID, MODEL_SHA256, "Load flow run",
                SimulationTaskType.LOAD_FLOW, status, 100,
                "{\"mode\":\"AC\",\"generateDiagram\":true,\"diagramType\":\"SLD\"}",
                "{\"resultObjectKey\":\"simulation/results/" + TASK_ID + "/result.json\"}",
                "simulation/results/" + TASK_ID + "/result.json", MODEL_SHA256,
                sldKey, nadKey,
                null, null, null, null, null,
                "trace-orig", USER_ID, CREATED_TIME,
                null, null, null, UPDATED_TIME,
                ModelSourceType.BUILT_IN, ModelFormat.XIIDM);
    }

    private static void assertDiagramError(ThrowingCallable call, int httpStatus,
                                           SimulationErrorCode errorCode, String expectedCode) {
        assertThatThrownBy(call).isInstanceOfSatisfying(CoreSimulationException.class, e -> {
            assertThat(e.getHttpStatus()).isEqualTo(httpStatus);
            assertThat(e.getSimulationErrorCode()).isEqualTo(errorCode);
            assertThat(e.getSimulationErrorCode().getCode()).isEqualTo(expectedCode);
        });
    }

    @Test
    void getTaskDiagramReturnsSvgBytesForSldDefaultAndNad() {
        properties.setDiagramEnabled(true);
        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.of(
                taskRowWithDiagrams(TENANT_ID, SimulationTaskStatus.SUCCEEDED, SLD_KEY, NAD_KEY)));
        when(storageService.readDiagram(SLD_KEY)).thenReturn(Optional.of(SLD_SVG));
        when(storageService.readDiagram(NAD_KEY)).thenReturn(Optional.of(NAD_SVG));
        SecurityUser user = engineerUser();

        assertThat(service.getTaskDiagram(user, TASK_ID, null)).isEqualTo(SLD_SVG);
        assertThat(service.getTaskDiagram(user, TASK_ID, "SLD")).isEqualTo(SLD_SVG);
        byte[] nad = service.getTaskDiagram(user, TASK_ID, "NAD");
        assertThat(nad).isEqualTo(NAD_SVG);
        assertThat(new String(nad, StandardCharsets.UTF_8)).startsWith("<svg");

        verify(storageService, times(2)).readDiagram(SLD_KEY);
        verify(storageService, times(1)).readDiagram(NAD_KEY);
    }

    @Test
    void getTaskDiagramRejectsInvalidTypeWith400BeforeTaskLookup() {
        properties.setDiagramEnabled(true);
        SecurityUser user = engineerUser();

        for (String invalid : List.of("", "sld", "nad", "XYZ", " SLD", "SLD ")) {
            assertThatThrownBy(() -> service.getTaskDiagram(user, TASK_ID, invalid))
                    .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT);
                        assertThat(e.getSimulationErrorCode().getCode()).isEqualTo("SIM-400-001");
                        assertThat(e.getHttpStatus()).isEqualTo(400);
                        assertThat(e.getDetails())
                                .containsEntry("field", "type")
                                .containsEntry("rejectedValue", invalid);
                    });
        }
        verifyNoInteractions(repository, storageService);
    }

    @Test
    void getTaskDiagramReturns501WhenDiagramDisabledBeforeAnyResourceCheck() {
        properties.setDiagramEnabled(false);
        SecurityUser customerUser = userWithAuthority(Authority.CUSTOMER_USER, TENANT_ID);

        assertFeatureNotAvailable(() -> service.getTaskDiagram(customerUser, TASK_ID, "XYZ"), "diagramEnabled");
        assertFeatureNotAvailable(() -> service.getTaskDiagram(engineerUser(), TASK_ID, null), "diagramEnabled");
        assertFeatureNotAvailable(() -> service.getTaskDiagram(TENANT_ID, TASK_ID), "diagramEnabled");

        verifyNoInteractions(repository, storageService, internalClient, kafkaBridge, wsNotifier, violationStubService);
    }

    @Test
    void getTaskDiagramMapsMissingTaskTo404AndForeignTenantTo403() {
        properties.setDiagramEnabled(true);
        SecurityUser engineer = engineerUser();

        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.empty());
        assertDiagramError(() -> service.getTaskDiagram(engineer, TASK_ID, "SLD"),
                404, SimulationErrorCode.TASK_NOT_FOUND, "SIM-404-002");

        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.of(
                taskRowWithDiagrams(OTHER_TENANT_ID, SimulationTaskStatus.SUCCEEDED, SLD_KEY, NAD_KEY)));
        assertDiagramError(() -> service.getTaskDiagram(engineer, TASK_ID, "SLD"),
                403, SimulationErrorCode.TENANT_ACCESS_DENIED, "SIM-403-002");
        verifyNoInteractions(storageService);

        when(storageService.readDiagram(SLD_KEY)).thenReturn(Optional.of(SLD_SVG));
        SecurityUser sysAdmin = userWithAuthority(Authority.SYS_ADMIN, TENANT_ID);
        assertThat(service.getTaskDiagram(sysAdmin, TASK_ID, "SLD")).isEqualTo(SLD_SVG);
    }

    @Test
    void getTaskDiagramReturns409ForNonSucceededTaskStates() {
        properties.setDiagramEnabled(true);
        SecurityUser user = engineerUser();

        for (SimulationTaskStatus status : List.of(SimulationTaskStatus.PENDING, SimulationTaskStatus.RUNNING,
                SimulationTaskStatus.FAILED, SimulationTaskStatus.TIMEOUT, SimulationTaskStatus.CANCELLED)) {
            when(repository.findTaskById(TASK_ID)).thenReturn(Optional.of(
                    taskRowWithDiagrams(TENANT_ID, status, SLD_KEY, NAD_KEY)));

            assertThatThrownBy(() -> service.getTaskDiagram(user, TASK_ID, "SLD"))
                    .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.TASK_STATE_CONFLICT);
                        assertThat(e.getSimulationErrorCode().getCode()).isEqualTo("SIM-409-001");
                        assertThat(e.getHttpStatus()).isEqualTo(409);
                        assertThat(e.getDetails())
                                .containsEntry("taskId", TASK_ID.toString())
                                .containsEntry("status", status.name());
                    });
        }
        verifyNoInteractions(storageService);
    }

    @Test
    void getTaskDiagramReturns404WhenNotGeneratedOrFileMissing() {
        properties.setDiagramEnabled(true);
        SecurityUser user = engineerUser();
        when(storageService.readDiagram(anyString())).thenReturn(Optional.empty());

        // generateDiagram=false: no diagram keys recorded and no SVG on disk
        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.of(
                taskRowWithDiagrams(TENANT_ID, SimulationTaskStatus.SUCCEEDED, null, null)));
        assertThatThrownBy(() -> service.getTaskDiagram(user, TASK_ID, "NAD"))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.RESULT_NOT_FOUND);
                    assertThat(e.getSimulationErrorCode().getCode()).isEqualTo("SIM-404-003");
                    assertThat(e.getHttpStatus()).isEqualTo(404);
                    assertThat(e.getDetails())
                            .containsEntry("taskId", TASK_ID.toString())
                            .containsEntry("type", "NAD");
                });
        verify(storageService).readDiagram(NAD_KEY);

        // recorded objectKey exists but the file is missing as well
        String recordedKey = "simulation/results/" + TASK_ID + "/diagram-custom-sld.svg";
        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.of(
                taskRowWithDiagrams(TENANT_ID, SimulationTaskStatus.SUCCEEDED, recordedKey, null)));
        assertDiagramError(() -> service.getTaskDiagram(user, TASK_ID, "SLD"),
                404, SimulationErrorCode.RESULT_NOT_FOUND, "SIM-404-003");
        verify(storageService).readDiagram(SLD_KEY);
        verify(storageService).readDiagram(recordedKey);
    }

    @Test
    void getTaskDiagramFallsBackToRecordedDiagramObjectKey() {
        properties.setDiagramEnabled(true);
        String recordedKey = "simulation/results/" + TASK_ID + "/diagram-custom-sld.svg";
        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.of(
                taskRowWithDiagrams(TENANT_ID, SimulationTaskStatus.SUCCEEDED, recordedKey, null)));
        when(storageService.readDiagram(SLD_KEY)).thenReturn(Optional.empty());
        when(storageService.readDiagram(recordedKey)).thenReturn(Optional.of(SLD_SVG));

        assertThat(service.getTaskDiagram(engineerUser(), TASK_ID, "SLD")).isEqualTo(SLD_SVG);
        verify(storageService).readDiagram(SLD_KEY);
        verify(storageService).readDiagram(recordedKey);
    }

    @Test
    void submitTaskNormalizesGenerateDiagramAndDiagramTypeIntoSnapshotAndRequest() {
        properties.setDiagramEnabled(true);
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(0L);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, false)));
        when(kafkaBridge.publishTaskRequest(any())).thenReturn(true);
        ObjectNode body = validBody();
        ((ObjectNode) body.get("parameters")).put("generateDiagram", true);
        ((ObjectNode) body.get("parameters")).put("diagramType", "NAD");

        SimulationTaskResponse response = service.submitTask(TENANT_ID, USER_ID, body, "trace-diagram");

        assertThat(response.status()).isEqualTo(SimulationTaskStatus.PENDING);
        assertThat(response.parameters().get("generateDiagram").asBoolean()).isTrue();
        assertThat(response.parameters().get("diagramType").asText()).isEqualTo("NAD");

        ArgumentCaptor<TaskRow> taskCaptor = ArgumentCaptor.forClass(TaskRow.class);
        verify(repository).insertTaskWithOutbox(taskCaptor.capture(), any());
        assertThat(taskCaptor.getValue().parametersJson())
                .contains("\"generateDiagram\":true")
                .contains("\"diagramType\":\"NAD\"");

        ArgumentCaptor<SimTaskRequestMessage> requestCaptor = ArgumentCaptor.forClass(SimTaskRequestMessage.class);
        verify(kafkaBridge).publishTaskRequest(requestCaptor.capture());
        assertThat(requestCaptor.getValue().parameters().get("generateDiagram").asBoolean()).isTrue();
        assertThat(requestCaptor.getValue().parameters().get("diagramType").asText()).isEqualTo("NAD");
        verify(internalClient).assertHealthy();
    }

    @Test
    void submitTaskDefaultsDiagramTypeToSldAndRejectsInvalidDiagramType() {
        properties.setDiagramEnabled(true);
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(0L);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, false)));
        when(kafkaBridge.publishTaskRequest(any())).thenReturn(true);
        ObjectNode body = validBody();
        ((ObjectNode) body.get("parameters")).put("generateDiagram", true);

        SimulationTaskResponse response = service.submitTask(TENANT_ID, USER_ID, body, "trace-diagram-default");

        assertThat(response.status()).isEqualTo(SimulationTaskStatus.PENDING);
        assertThat(response.parameters().get("diagramType").asText()).isEqualTo("SLD");
        assertThat(response.parameters().get("generateDiagram").asBoolean()).isTrue();

        for (String invalid : List.of("", "sld", "XYZ")) {
            ObjectNode invalidBody = validBody();
            ((ObjectNode) invalidBody.get("parameters")).put("diagramType", invalid);
            assertThatThrownBy(() -> service.submitTask(TENANT_ID, USER_ID, invalidBody, "trace-bad-diagram"))
                    .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT);
                        assertThat(e.getSimulationErrorCode().getCode()).isEqualTo("SIM-400-001");
                        assertThat(e.getHttpStatus()).isEqualTo(400);
                        assertThat(e.getDetails()).containsEntry("field", "diagramType");
                    });
        }
        verify(repository, times(1)).insertTaskWithOutbox(any(), any());
        verify(internalClient, times(1)).assertHealthy();
    }

    @Test
    void submitTaskWithGenerateDiagramWhenSwitchDisabledIsNotBlocked() {
        properties.setDiagramEnabled(false);
        when(repository.countActiveTasks(TENANT_ID)).thenReturn(0L);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, false)));
        when(kafkaBridge.publishTaskRequest(any())).thenReturn(true);
        ObjectNode body = validBody();
        ((ObjectNode) body.get("parameters")).put("generateDiagram", true);
        ((ObjectNode) body.get("parameters")).put("diagramType", "NAD");

        SimulationTaskResponse response = service.submitTask(TENANT_ID, USER_ID, body, "trace-diagram-off");

        assertThat(response.status()).isEqualTo(SimulationTaskStatus.PENDING);
        assertThat(response.parameters().get("generateDiagram").asBoolean()).isFalse();
        assertThat(response.parameters().get("diagramType").asText()).isEqualTo("NAD");
        verify(repository).insertTaskWithOutbox(any(), any());
    }

    // --- PBI-12 task search filters (AC-12-1) ---

    @Test
    void listTasksAppliesTaskTypeAndTimestampFilters() {
        long from = Instant.parse("2026-12-01T00:00:00Z").toEpochMilli();
        long to = Instant.parse("2026-12-31T23:59:59Z").toEpochMilli();
        when(repository.listTasks(TENANT_ID, 1, 10, SimulationTaskStatus.SUCCEEDED, MODEL_ID,
                SimulationTaskType.N1_SECURITY_ANALYSIS, from, to))
                .thenReturn(new PageResult<>(List.of(n1TaskRow(TENANT_ID, SimulationTaskStatus.SUCCEEDED)), 1L));

        var page = service.listTasks(TENANT_ID, 1, 10, "SUCCEEDED", MODEL_ID, "N1_SECURITY_ANALYSIS",
                "2026-12-01T00:00:00Z", "2026-12-31T23:59:59Z");

        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(10);
        assertThat(page.total()).isEqualTo(1L);
        assertThat(page.items()).hasSize(1);
        assertThat(page.items().get(0).taskType()).isEqualTo(SimulationTaskType.N1_SECURITY_ANALYSIS);
    }

    @Test
    void listTasksRejectsInvalidPagingAndTimestampsWith400() {
        assertBadRequest(() -> service.listTasks(TENANT_ID, -1, 20, null, null, null, null, null), "page");
        assertBadRequest(() -> service.listTasks(TENANT_ID, 0, 0, null, null, null, null, null), "size");
        assertBadRequest(() -> service.listTasks(TENANT_ID, 0, 101, null, null, null, null, null), "size");
        assertBadRequest(() -> service.listTasks(TENANT_ID, 0, 20, null, null, null, "not-a-date", null),
                "createdFrom");
        assertBadRequest(() -> service.listTasks(TENANT_ID, 0, 20, null, null, null, null, "2026-12-99"), "createdTo");
        assertBadRequest(() -> service.listTasks(TENANT_ID, 0, 20, null, null, null,
                "2026-12-31T00:00:00Z", "2026-12-01T00:00:00Z"), "createdFrom");
        assertBadRequest(() -> service.listTasks(TENANT_ID, 0, 20, null, null, "BOGUS", null, null), "taskType");
        verifyNoInteractions(repository);
    }

    private static void assertBadRequest(ThrowingCallable call, String field) {
        assertThatThrownBy(call).isInstanceOfSatisfying(CoreSimulationException.class, e -> {
            assertThat(e.getHttpStatus()).isEqualTo(400);
            assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT);
            assertThat(e.getSimulationErrorCode().getCode()).isEqualTo("SIM-400-001");
            assertThat(e.getDetails()).containsEntry("field", field);
        });
    }

    // --- PBI-12 manual cancel (AC-12-3..12-6) ---

    @Test
    void cancelTaskReturns501WithoutSideEffectsWhenFeatureDisabled() {
        SecurityUser user = engineerUser();
        assertThatThrownBy(() -> service.cancelTask(user, TASK_ID))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getHttpStatus()).isEqualTo(501);
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.FEATURE_NOT_AVAILABLE);
                    assertThat(e.getSimulationErrorCode().getCode()).isEqualTo("SIM-501-001");
                });
        verifyNoInteractions(repository, internalClient, wsNotifier, storageService);
    }

    @Test
    void cancelTaskReturns404And403ForMissingOrForeignTasks() {
        properties.setCancelEnabled(true);
        SecurityUser user = engineerUser();

        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.empty());
        assertCoreException(() -> service.cancelTask(user, TASK_ID), 404, SimulationErrorCode.TASK_NOT_FOUND);

        when(repository.findTaskById(TASK_ID))
                .thenReturn(Optional.of(taskRow(OTHER_TENANT_ID, SimulationTaskStatus.RUNNING)));
        assertCoreException(() -> service.cancelTask(user, TASK_ID), 403, SimulationErrorCode.TENANT_ACCESS_DENIED);

        verify(repository, never()).updateStatusMonotonic(any());
        verifyNoInteractions(internalClient, wsNotifier);
    }

    @Test
    void cancelTaskReturns409ForTerminalTaskAndKeepsStateUntouched() {
        properties.setCancelEnabled(true);
        SecurityUser user = engineerUser();
        for (SimulationTaskStatus terminal : List.of(SimulationTaskStatus.SUCCEEDED, SimulationTaskStatus.FAILED,
                SimulationTaskStatus.TIMEOUT, SimulationTaskStatus.CANCELLED)) {
            when(repository.findTaskById(TASK_ID)).thenReturn(Optional.of(taskRow(TENANT_ID, terminal)));

            assertThatThrownBy(() -> service.cancelTask(user, TASK_ID))
                    .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                        assertThat(e.getHttpStatus()).isEqualTo(409);
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.TASK_STATE_CONFLICT);
                        assertThat(e.getSimulationErrorCode().getCode()).isEqualTo("SIM-409-001");
                        assertThat(e.getDetails()).containsEntry("status", terminal.name());
                    });
        }
        verify(repository, never()).updateStatusMonotonic(any());
        verifyNoInteractions(internalClient, wsNotifier);
    }

    @Test
    void cancelPendingTaskAtomicallyMovesToCancelledAndPushesWs() {
        properties.setCancelEnabled(true);
        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.PENDING)));
        when(repository.updateStatusMonotonic(any())).thenReturn(true);

        SimulationTaskResponse response = service.cancelTask(engineerUser(), TASK_ID);

        assertThat(response.status()).isEqualTo(SimulationTaskStatus.CANCELLED);
        assertThat(response.progressPercent()).isEqualTo(100);
        assertThat(response.finishedAt()).isNotNull();
        assertThat(response.error()).isNull();

        ArgumentCaptor<TaskRow> captor = ArgumentCaptor.forClass(TaskRow.class);
        verify(repository).updateStatusMonotonic(captor.capture());
        TaskRow updated = captor.getValue();
        assertThat(updated.status()).isEqualTo(SimulationTaskStatus.CANCELLED);
        assertThat(updated.progressPercent()).isEqualTo(100);
        assertThat(updated.resultObjectKey()).isNull();
        assertThat(updated.finishedTime()).isNotNull();

        verify(internalClient, never()).cancelTask(any());
        verify(wsNotifier).notifyStatus(eq(TENANT_ID.toString()), eq(TASK_ID.toString()),
                eq(SimulationTaskStatus.CANCELLED), eq(100), anyString(), isNull(), eq("trace-orig"));
    }

    @Test
    void cancelRunningTaskCallsInternalCancelAndSwallowsItsFailure() {
        properties.setCancelEnabled(true);
        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.RUNNING)));
        when(repository.updateStatusMonotonic(any())).thenReturn(true);
        doThrow(CoreSimulationException.serviceUnavailable()).when(internalClient).cancelTask(TASK_ID);

        SimulationTaskResponse response = service.cancelTask(engineerUser(), TASK_ID);

        assertThat(response.status()).isEqualTo(SimulationTaskStatus.CANCELLED);
        verify(internalClient).cancelTask(TASK_ID);
        verify(wsNotifier).notifyStatus(eq(TENANT_ID.toString()), eq(TASK_ID.toString()),
                eq(SimulationTaskStatus.CANCELLED), eq(100), anyString(), isNull(), eq("trace-orig"));
    }

    @Test
    void lateSimTaskResAfterCancelIsIgnoredIdempotently() {
        properties.setCancelEnabled(true);
        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.CANCELLED)));
        when(repository.updateStatusMonotonic(any())).thenReturn(false);

        assertThat(service.handleTaskResponse(responseMessage(TENANT_ID.toString(), TASK_ID.toString(),
                SimulationTaskStatus.SUCCEEDED, 100, null, null))).isFalse();

        verify(wsNotifier, never()).notifyStatus(anyString(), anyString(), any(), anyInt(), anyString(), any(),
                anyString());
        verifyNoInteractions(violationStubService, storageService);
    }

    @Test
    void handleTaskResponsePersistsCancelledAndTimeoutTerminalStates() {
        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.RUNNING)));
        when(repository.updateStatusMonotonic(any())).thenReturn(true);

        assertThat(service.handleTaskResponse(responseMessage(TENANT_ID.toString(), TASK_ID.toString(),
                SimulationTaskStatus.CANCELLED, 40, null, null))).isTrue();

        ArgumentCaptor<TaskRow> cancelledCaptor = ArgumentCaptor.forClass(TaskRow.class);
        verify(repository).updateStatusMonotonic(cancelledCaptor.capture());
        TaskRow cancelled = cancelledCaptor.getValue();
        assertThat(cancelled.status()).isEqualTo(SimulationTaskStatus.CANCELLED);
        assertThat(cancelled.progressPercent()).isEqualTo(100);
        assertThat(cancelled.finishedTime()).isNotNull();

        assertThat(service.handleTaskResponse(responseMessage(TENANT_ID.toString(), TASK_ID.toString(),
                SimulationTaskStatus.TIMEOUT, 30, null, null))).isTrue();
        // Fresh captor: reusing the first one would re-capture invocation #1 ahead of the new one.
        ArgumentCaptor<TaskRow> timeoutCaptor = ArgumentCaptor.forClass(TaskRow.class);
        verify(repository, times(2)).updateStatusMonotonic(timeoutCaptor.capture());
        TaskRow timedOut = timeoutCaptor.getAllValues().get(1);
        assertThat(timedOut.status()).isEqualTo(SimulationTaskStatus.TIMEOUT);
        assertThat(timedOut.progressPercent()).isEqualTo(100);
        assertThat(timedOut.errorCode()).isEqualTo("SIM-408-001");
        assertThat(timedOut.errorReason()).isEqualTo("TIMEOUT");
        assertThat(timedOut.errorMessage()).isEqualTo("Task timed out");
        assertThat(timedOut.errorRetryable()).isFalse();
    }

    // --- PBI-12 timeout Saga fallback (AC-12-7 / AC-12-8) ---

    @Test
    void sweepTimedOutTasksIsNoOpWhenTimeoutDisabled() {
        properties.setTimeoutEnabled(false);
        assertThat(service.sweepTimedOutTasks()).isEqualTo(0);
        verifyNoInteractions(repository, internalClient, wsNotifier);
    }

    @Test
    void sweepTimedOutTasksMarksOverdueTasksTimeoutAndNotifies() {
        properties.setTimeoutEnabled(true);
        properties.setTaskTimeoutSeconds(60);
        TaskRow pending = taskRow(TENANT_ID, SimulationTaskStatus.PENDING);
        TaskRow running = taskRow(TENANT_ID, SimulationTaskStatus.RUNNING);
        ArgumentCaptor<Long> pendingCutoff = ArgumentCaptor.forClass(Long.class);
        ArgumentCaptor<Long> runningCutoff = ArgumentCaptor.forClass(Long.class);
        when(repository.listTimedOutActiveTasks(pendingCutoff.capture(), runningCutoff.capture()))
                .thenReturn(List.of(pending, running));
        when(repository.updateStatusMonotonic(any())).thenReturn(true);

        int swept = service.sweepTimedOutTasks();

        assertThat(swept).isEqualTo(2);
        long now = System.currentTimeMillis();
        assertThat(pendingCutoff.getValue()).isBetween(now - 61_000L, now - 59_000L);
        assertThat(runningCutoff.getValue()).isBetween(now - 63_000L, now - 61_000L);

        ArgumentCaptor<TaskRow> captor = ArgumentCaptor.forClass(TaskRow.class);
        verify(repository, times(2)).updateStatusMonotonic(captor.capture());
        for (TaskRow updated : captor.getAllValues()) {
            assertThat(updated.status()).isEqualTo(SimulationTaskStatus.TIMEOUT);
            assertThat(updated.progressPercent()).isEqualTo(100);
            assertThat(updated.errorCode()).isEqualTo("SIM-408-001");
            assertThat(updated.errorReason()).isEqualTo("TIMEOUT");
            assertThat(updated.errorMessage()).isEqualTo("Task timed out");
            assertThat(updated.errorRetryable()).isFalse();
            assertThat(updated.finishedTime()).isNotNull();
        }
        verify(internalClient, times(2)).cancelTask(TASK_ID);
        verify(wsNotifier, times(2)).notifyStatus(eq(TENANT_ID.toString()), eq(TASK_ID.toString()),
                eq(SimulationTaskStatus.TIMEOUT), eq(100), anyString(), eq("SIM-408-001"), eq("trace-orig"));
    }

    @Test
    void sweepTimedOutTasksSkipsTasksUpdatedConcurrently() {
        properties.setTimeoutEnabled(true);
        when(repository.listTimedOutActiveTasks(anyLong(), anyLong()))
                .thenReturn(List.of(taskRow(TENANT_ID, SimulationTaskStatus.PENDING)));
        when(repository.updateStatusMonotonic(any())).thenReturn(false);

        assertThat(service.sweepTimedOutTasks()).isEqualTo(0);
        verifyNoInteractions(internalClient, wsNotifier);
    }

    // --- Sprint 4 PBI-21 idempotent replay must observe a committed DB row ---

    private SimulationOrchestrationService clusterService(SimulationClusterAdmissionService admissionService) {
        return new SimulationOrchestrationService(properties, internalClient, storageService, repository,
                validator, violationStubService, wsNotifier, kafkaBridge, null, admissionService);
    }

    private static SimulationClusterAdmissionService hitAdmission(UUID taskId) {
        SimulationClusterAdmissionService admissionService = mock(SimulationClusterAdmissionService.class);
        when(admissionService.isActive()).thenReturn(true);
        when(admissionService.admit(eq(TENANT_ID), eq(USER_ID),
                eq(SimulationClusterAdmissionService.ROUTE_SUBMIT_TASK), eq("idem-replay"),
                anyString(), any(UUID.class)))
                .thenReturn(new AdmissionDecision(Outcome.HIT, taskId, 0L, 4L));
        return admissionService;
    }

    @Test
    void idempotentReplayWaitsForDelayedCommitAndReturnsCommittedDatabaseRow() {
        SimulationClusterAdmissionService admissionService = hitAdmission(TASK_ID);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, false)));
        when(repository.findTaskById(TASK_ID))
                .thenReturn(Optional.empty(), Optional.of(taskRow(TENANT_ID, SimulationTaskStatus.SUCCEEDED)));

        SimulationTaskResponse response = clusterService(admissionService).submitTask(
                TENANT_ID, USER_ID, validBody(), "trace-replay", "idem-replay");

        assertThat(response.taskId()).isEqualTo(TASK_ID.toString());
        assertThat(response.status()).isEqualTo(SimulationTaskStatus.SUCCEEDED);
        assertThat(response.traceId()).isEqualTo("trace-orig");
        assertThat(response.createdBy()).isEqualTo(USER_ID.toString());
        verify(repository, times(2)).findTaskById(TASK_ID);
        verify(repository, never()).insertTaskWithOutbox(any(), any());
        verify(admissionService, never()).release(any());
    }

    @Test
    void idempotentReplayTimesOutWith503InsteadOfFabricatingPendingTask() {
        SimulationClusterAdmissionService admissionService = hitAdmission(TASK_ID);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, false)));
        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> clusterService(admissionService).submitTask(
                TENANT_ID, USER_ID, validBody(), "trace-replay", "idem-replay"))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getHttpStatus()).isEqualTo(503);
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.SERVICE_UNAVAILABLE);
                });
        verify(repository, never()).insertTaskWithOutbox(any(), any());
        verify(admissionService, never()).release(any());
    }

    @Test
    void idempotentReplayDatabaseFailureThrows503() {
        SimulationClusterAdmissionService admissionService = hitAdmission(TASK_ID);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, false)));
        when(repository.findTaskById(TASK_ID)).thenThrow(new RuntimeException("db unavailable"));

        assertThatThrownBy(() -> clusterService(admissionService).submitTask(
                TENANT_ID, USER_ID, validBody(), "trace-replay", "idem-replay"))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getHttpStatus()).isEqualTo(503);
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.SERVICE_UNAVAILABLE);
                });
        verify(repository, times(1)).findTaskById(TASK_ID);
    }

    @Test
    void idempotentReplayRejectsRowOwnedByAnotherTenantOrUser() {
        SimulationClusterAdmissionService tenantAdmission = hitAdmission(TASK_ID);
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow(TENANT_ID, false)));
        when(repository.findTaskById(TASK_ID))
                .thenReturn(Optional.of(taskRow(OTHER_TENANT_ID, SimulationTaskStatus.PENDING)));

        assertThatThrownBy(() -> clusterService(tenantAdmission).submitTask(
                TENANT_ID, USER_ID, validBody(), "trace-replay", "idem-replay"))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getHttpStatus()).isEqualTo(403);
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.TENANT_ACCESS_DENIED);
                });

        SimulationClusterAdmissionService userAdmission = hitAdmission(TASK_ID);
        when(repository.findTaskById(TASK_ID))
                .thenReturn(Optional.of(taskRowCreatedBy(TENANT_ID, UUID.randomUUID(),
                        SimulationTaskStatus.PENDING)));

        assertThatThrownBy(() -> clusterService(userAdmission).submitTask(
                TENANT_ID, USER_ID, validBody(), "trace-replay", "idem-replay"))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getHttpStatus()).isEqualTo(403);
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.TENANT_ACCESS_DENIED);
                });
    }
}
