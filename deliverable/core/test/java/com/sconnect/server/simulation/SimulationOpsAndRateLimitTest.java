// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sconnect.server.common.data.User;
import com.sconnect.server.common.data.id.CustomerId;
import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.common.data.id.UserId;
import com.sconnect.server.common.data.security.Authority;
import com.sconnect.server.dao.user.UserService;
import com.sconnect.server.service.security.model.SecurityUser;
import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.dao.SimulationRepository;
import com.sconnect.server.simulation.dao.SimulationRepository.ModelRow;
import com.sconnect.server.simulation.dao.SimulationRepository.TaskRow;
import com.sconnect.server.simulation.kafka.CoreSimulationKafkaBridge;
import com.sconnect.server.simulation.model.CoreSimulationContracts.BuiltInCase;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ModelFormat;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ModelSourceType;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorCode;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskStatus;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskType;
import com.sconnect.server.simulation.model.CoreSimulationException;
import com.sconnect.server.simulation.service.CoreSharedStorageService;
import com.sconnect.server.simulation.service.SimulationInternalClient;
import com.sconnect.server.simulation.service.SimulationInternalClient.ReplicaMetricsSnapshot;
import com.sconnect.server.simulation.service.SimulationLiveRoleService;
import com.sconnect.server.simulation.service.SimulationOpsAndGovernanceService;
import com.sconnect.server.simulation.service.SimulationOpsAndGovernanceService.RoleGovernanceResponse;
import com.sconnect.server.simulation.service.SimulationOpsAndGovernanceService.SimulationOpsResponse;
import com.sconnect.server.simulation.service.SimulationOrchestrationService;
import com.sconnect.server.simulation.service.SimulationParameterValidator;
import com.sconnect.server.simulation.service.SimulationViolationStubService;
import com.sconnect.server.simulation.service.SimulationWsNotifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Sprint 3 PBI-13 / PBI-14 / PBI-15 / AC-D1 1:1 unit tests for Ops aggregation, instant role
 * grant/revocation, global 429 rate-limiting, 503 degradation precedence and parameter bounds.
 */
class SimulationOpsAndRateLimitTest {

    private static final UUID TENANT_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID TENANT_B = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID ADMIN_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID TARGET_USER_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID MODEL_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID TASK_ID = UUID.fromString("66666666-6666-6666-6666-666666666666");

    private CoreSimulationProperties properties;
    private SimulationInternalClient internalClient;
    private CoreSharedStorageService storageService;
    private SimulationRepository repository;
    private SimulationParameterValidator validator;
    private SimulationViolationStubService violationStubService;
    private SimulationWsNotifier wsNotifier;
    private CoreSimulationKafkaBridge kafkaBridge;
    private UserService userService;
    private SimulationLiveRoleService liveRoleService;
    private SimulationOpsAndGovernanceService opsService;
    private SimulationOrchestrationService orchestrationService;

    @BeforeEach
    void setUp() {
        properties = new CoreSimulationProperties();
        properties.setRateLimitEnabled(true);
        properties.setN1Enabled(true);
        properties.setCancelEnabled(true);
        properties.setMaxConcurrent(2);
        properties.setQueueCapacity(10);
        properties.setInternalUrls("http://simulation-service-1:28193,http://simulation-service-2:28193");

        internalClient = mock(SimulationInternalClient.class);
        storageService = mock(CoreSharedStorageService.class);
        repository = mock(SimulationRepository.class);
        validator = new SimulationParameterValidator(properties);
        violationStubService = mock(SimulationViolationStubService.class);
        wsNotifier = mock(SimulationWsNotifier.class);
        kafkaBridge = mock(CoreSimulationKafkaBridge.class);
        userService = mock(UserService.class);
        liveRoleService = new SimulationLiveRoleService(userService);
        opsService = new SimulationOpsAndGovernanceService(
                properties, internalClient, repository, userService, liveRoleService);
        orchestrationService = new SimulationOrchestrationService(
                properties, internalClient, storageService, repository, validator,
                violationStubService, wsNotifier, kafkaBridge, opsService);
    }

    @Test
    void propertiesValidateFrozenConcurrencyAndQueueBounds() {
        assertThat(properties.resolvedInternalUrls()).containsExactly(
                "http://simulation-service-1:28193", "http://simulation-service-2:28193");
        assertThatCode(properties::validate).doesNotThrowAnyException();

        properties.setMaxConcurrent(0);
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalArgumentException.class);
        properties.setMaxConcurrent(9);
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalArgumentException.class);
        properties.setMaxConcurrent(2);

        properties.setQueueCapacity(0);
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalArgumentException.class);
        properties.setQueueCapacity(51);
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void opsSnapshotAggregatesTwoReplicasAndComputesExactP95() {
        when(repository.listRecentTerminalDurations(TENANT_A, 50))
                .thenReturn(List.of(100L, 200L, 300L, 400L, 500L, 600L, 700L, 800L, 900L, 1000L));
        when(repository.countGlobalActiveTasks()).thenReturn(3L);
        when(internalClient.scrapeReplicaMetrics()).thenReturn(List.of(
                new ReplicaMetricsSnapshot("simulation-service-1", "http://simulation-service-1:28193",
                        "UP", "UP", 1, 2, 120_000_000L, 512_000_000L, Instant.now().toString()),
                new ReplicaMetricsSnapshot("simulation-service-2", "http://simulation-service-2:28193",
                        "DOWN", "DOWN", null, null, null, null, Instant.now().toString())));

        SimulationOpsResponse ops = opsService.getOpsSnapshot(securityUser(ADMIN_ID, TENANT_A, Authority.TENANT_ADMIN), "tr-ops");

        assertThat(ops.serviceVersion()).isEqualTo("4.4.4");
        assertThat(ops.healthyReplicas()).isEqualTo(1);
        assertThat(ops.totalReplicas()).isEqualTo(2);
        assertThat(ops.capacity()).isEqualTo(12L);
        assertThat(ops.inFlight()).isEqualTo(3L);
        assertThat(ops.p95DurationMs()).isEqualTo(1000L);
        assertThat(ops.replicas()).hasSize(2);
        assertThat(ops.replicas().get(0).status()).isEqualTo("UP");
        assertThat(ops.replicas().get(0).stale()).isFalse();
        assertThat(ops.replicas().get(1).status()).isEqualTo("DOWN");
        assertThat(ops.replicas().get(1).stale()).isTrue();
        assertThat(ops.replicas().get(1).activeThreads()).isNull();
    }

    @Test
    void opsSnapshotRejectsNonAdminRolesWith403Sim403001() {
        assertThatThrownBy(() -> opsService.getOpsSnapshot(
                securityUser(TARGET_USER_ID, TENANT_A, Authority.SIMULATION_ENGINEER), "tr-1"))
                .isInstanceOf(CoreSimulationException.class)
                .extracting(e -> ((CoreSimulationException) e).getSimulationErrorCode())
                .isEqualTo(SimulationErrorCode.ROLE_NOT_ALLOWED);

        assertThatThrownBy(() -> opsService.getOpsSnapshot(
                securityUser(TARGET_USER_ID, TENANT_A, Authority.CUSTOMER_USER), "tr-2"))
                .isInstanceOf(CoreSimulationException.class)
                .extracting(e -> ((CoreSimulationException) e).getSimulationErrorCode())
                .isEqualTo(SimulationErrorCode.ROLE_NOT_ALLOWED);
    }

    @Test
    void grantAndRevokeTakeImmediateEffectOnLiveRoleGuardAndRecordAudit() {
        CustomerId originalCustomer = new CustomerId(UUID.fromString("77777777-7777-7777-7777-777777777777"));
        User target = new User(new UserId(TARGET_USER_ID));
        target.setTenantId(TenantId.fromUUID(TENANT_A));
        target.setCustomerId(originalCustomer);
        target.setAuthority(Authority.CUSTOMER_USER);
        when(userService.findUserById(TenantId.SYS_TENANT_ID, new UserId(TARGET_USER_ID))).thenReturn(target);
        when(userService.saveUser(any(), any(), eq(false))).thenAnswer(inv -> inv.getArgument(1));

        SecurityUser admin = securityUser(ADMIN_ID, TENANT_A, Authority.TENANT_ADMIN);
        RoleGovernanceResponse granted = opsService.grantSimulationEngineer(admin, TARGET_USER_ID, "tr-grant");
        assertThat(granted.action()).isEqualTo("GRANTED");
        assertThat(granted.authority()).isEqualTo("SIMULATION_ENGINEER");
        assertThat(target.getCustomerId().isNullUid()).isTrue();
        verify(userService).saveUser(eq(TenantId.fromUUID(TENANT_A)), eq(target), eq(false));

        SecurityUser oldJwtUser = securityUser(TARGET_USER_ID, TENANT_A, Authority.SIMULATION_ENGINEER);
        assertThatCode(() -> liveRoleService.assertCanWriteSimulation(oldJwtUser)).doesNotThrowAnyException();

        RoleGovernanceResponse revoked = opsService.revokeSimulationEngineer(admin, TARGET_USER_ID, "tr-revoke");
        assertThat(revoked.action()).isEqualTo("REVOKED");
        assertThat(revoked.authority()).isEqualTo("CUSTOMER_USER");
        assertThat(target.getCustomerId()).isEqualTo(originalCustomer);

        // Old JWT carrying SIMULATION_ENGINEER is immediately blocked with 403 SIM-403-001
        assertThatThrownBy(() -> liveRoleService.assertCanReadSimulation(oldJwtUser))
                .isInstanceOf(CoreSimulationException.class)
                .extracting(e -> ((CoreSimulationException) e).getSimulationErrorCode())
                .isEqualTo(SimulationErrorCode.ROLE_NOT_ALLOWED);
        assertThat(opsService.listAuditRecords(admin, "ROLE_", 10)).hasSize(2);
    }

    @Test
    void crossTenantGovernanceIsBlockedWith403Sim403002AndAudited() {
        User foreign = new User(new UserId(TARGET_USER_ID));
        foreign.setTenantId(TenantId.fromUUID(TENANT_B));
        foreign.setAuthority(Authority.CUSTOMER_USER);
        when(userService.findUserById(TenantId.SYS_TENANT_ID, new UserId(TARGET_USER_ID))).thenReturn(foreign);

        SecurityUser tenantAAdmin = securityUser(ADMIN_ID, TENANT_A, Authority.TENANT_ADMIN);
        assertThatThrownBy(() -> opsService.grantSimulationEngineer(tenantAAdmin, TARGET_USER_ID, "tr-xtenant"))
                .isInstanceOf(CoreSimulationException.class)
                .extracting(e -> ((CoreSimulationException) e).getSimulationErrorCode())
                .isEqualTo(SimulationErrorCode.TENANT_ACCESS_DENIED);
        verify(userService, never()).saveUser(any(), any());
        verify(userService, never()).saveUser(any(), any(), eq(false));
        assertThat(opsService.listAuditRecords(tenantAAdmin, "ROLE_GRANT", 10)).hasSize(1);
    }

    @Test
    void sprint3PrecedenceValidationBefore503Before429AndZeroSideEffects() {
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow()));
        // 1) Invalid request (400) precedes 503 and 429 even if capacity is full and replicas are down
        ObjectNode badBody = validBody();
        ((ObjectNode) badBody.get("parameters")).put("mode", "BOGUS");
        assertThatThrownBy(() -> orchestrationService.submitTask(TENANT_A, TARGET_USER_ID, badBody, "tr-400"))
                .isInstanceOf(CoreSimulationException.class)
                .extracting(e -> ((CoreSimulationException) e).getSimulationErrorCode())
                .isEqualTo(SimulationErrorCode.INVALID_ARGUMENT);
        verify(internalClient, never()).assertHealthy();
        verify(repository, never()).insertTaskWithOutbox(any(), any());

        // 2) Degradation (503) precedes 429 when all replicas are down
        doThrow(CoreSimulationException.serviceUnavailable()).when(internalClient).assertHealthy();
        when(repository.countGlobalActiveTasks()).thenReturn(24L);
        assertThatThrownBy(() -> orchestrationService.submitTask(TENANT_A, TARGET_USER_ID, validBody(), "tr-503"))
                .isInstanceOf(CoreSimulationException.class)
                .extracting(e -> ((CoreSimulationException) e).getSimulationErrorCode())
                .isEqualTo(SimulationErrorCode.SERVICE_UNAVAILABLE);
        verify(repository, never()).insertTaskWithOutbox(any(), any());
        verifyNoInteractions(kafkaBridge);
    }

    @Test
    void globalRateLimitAcceptsAt23AndRejectsAt24ForTwoReplicasAnd12ForOneReplica() {
        when(repository.findModelById(MODEL_ID)).thenReturn(Optional.of(modelRow()));
        when(kafkaBridge.publishTaskRequest(any())).thenReturn(true);

        // Two healthy replicas -> capacity 24
        when(internalClient.healthyReplicaCount()).thenReturn(2);
        when(repository.countGlobalActiveTasks()).thenReturn(23L);
        SimulationTaskResponse accepted = orchestrationService.submitTask(TENANT_A, TARGET_USER_ID, validBody(), "tr-24");
        assertThat(accepted.status()).isEqualTo(SimulationTaskStatus.PENDING);

        when(repository.countGlobalActiveTasks()).thenReturn(24L);
        assertThatThrownBy(() -> orchestrationService.submitTask(TENANT_A, TARGET_USER_ID, validBody(), "tr-25"))
                .isInstanceOf(CoreSimulationException.class)
                .extracting(e -> ((CoreSimulationException) e).getSimulationErrorCode())
                .isEqualTo(SimulationErrorCode.CAPACITY_EXCEEDED);

        // Single healthy replica -> capacity shrinks to 12
        when(internalClient.healthyReplicaCount()).thenReturn(1);
        when(repository.countGlobalActiveTasks()).thenReturn(12L);
        assertThatThrownBy(() -> orchestrationService.submitTask(TENANT_A, TARGET_USER_ID, validBody(), "tr-13"))
                .isInstanceOf(CoreSimulationException.class)
                .extracting(e -> ((CoreSimulationException) e).getSimulationErrorCode())
                .isEqualTo(SimulationErrorCode.CAPACITY_EXCEEDED);
    }

    @Test
    void degradedCancelReturnsCurrentNonTerminalStateWithoutFabricatingCancelled() {
        TaskRow running = new TaskRow(TASK_ID, TENANT_A, MODEL_ID, "a".repeat(64), "t",
                SimulationTaskType.LOAD_FLOW, SimulationTaskStatus.RUNNING, 10, "{}", null, null, null,
                null, null, null, null, null, null, null, "tr-c", TARGET_USER_ID, 1000L, 1100L, null,
                null, 1100L, ModelSourceType.BUILT_IN, ModelFormat.XIIDM);
        when(repository.findTaskById(TASK_ID)).thenReturn(Optional.of(running));
        when(internalClient.healthyReplicaCount()).thenReturn(0);

        SimulationTaskResponse res = orchestrationService.cancelTask(
                securityUser(TARGET_USER_ID, TENANT_A, Authority.SIMULATION_ENGINEER), TASK_ID);
        assertThat(res.status()).isEqualTo(SimulationTaskStatus.RUNNING);
        verify(repository, never()).updateStatusMonotonic(any());
    }

    @Test
    void acD1EmptyMissingDuplicateInvalidTypeContingenciesMapToSim400005() {
        // Missing contingencies -> SIM-400-005
        ObjectNode missing = validN1Body();
        ((ObjectNode) missing.get("parameters")).remove("contingencies");
        assertThatThrownBy(() -> validator.validate(missing))
                .isInstanceOf(CoreSimulationException.class)
                .extracting(e -> ((CoreSimulationException) e).getSimulationErrorCode())
                .isEqualTo(SimulationErrorCode.INVALID_CONTINGENCY_SET);

        // Empty contingencies -> SIM-400-005
        ObjectNode empty = validN1Body();
        ((ObjectNode) empty.get("parameters")).putArray("contingencies");
        assertThatThrownBy(() -> validator.validate(empty))
                .isInstanceOf(CoreSimulationException.class)
                .extracting(e -> ((CoreSimulationException) e).getSimulationErrorCode())
                .isEqualTo(SimulationErrorCode.INVALID_CONTINGENCY_SET);

        // Duplicate contingencyId -> SIM-400-005
        ObjectNode dup = validN1Body();
        ((com.fasterxml.jackson.databind.node.ArrayNode) dup.get("parameters").get("contingencies"))
                .addObject().put("contingencyId", "C-1").put("elementId", "L2").put("elementType", "BRANCH");
        assertThatThrownBy(() -> validator.validate(dup))
                .isInstanceOf(CoreSimulationException.class)
                .extracting(e -> ((CoreSimulationException) e).getSimulationErrorCode())
                .isEqualTo(SimulationErrorCode.INVALID_CONTINGENCY_SET);
    }

    private static SecurityUser securityUser(UUID userId, UUID tenantId, Authority authority) {
        User u = new User(new UserId(userId));
        u.setTenantId(TenantId.fromUUID(tenantId));
        u.setAuthority(authority);
        return new SecurityUser(u, true, null, null);
    }

    private static ModelRow modelRow() {
        return new ModelRow(MODEL_ID, TENANT_A, "IEEE_14", ModelSourceType.BUILT_IN, BuiltInCase.IEEE_14,
                ModelFormat.XIIDM, "simulation/models/t/m/model.xiidm", "a".repeat(64), 1000L, 14, 20, 5,
                false, TARGET_USER_ID, 1000L);
    }

    private static ObjectNode validBody() {
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.put("name", "lf-test");
        body.put("taskType", "LOAD_FLOW");
        body.put("modelId", MODEL_ID.toString());
        body.putObject("parameters").put("mode", "AC");
        return body;
    }

    private static ObjectNode validN1Body() {
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.put("name", "n1-test");
        body.put("taskType", "N1_SECURITY_ANALYSIS");
        body.put("modelId", MODEL_ID.toString());
        ObjectNode p = body.putObject("parameters");
        p.put("mode", "AC");
        p.putArray("contingencies").addObject()
                .put("contingencyId", "C-1").put("elementId", "L1").put("elementType", "BRANCH");
        return body;
    }
}
