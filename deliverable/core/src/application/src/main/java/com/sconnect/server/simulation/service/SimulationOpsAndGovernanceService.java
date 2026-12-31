// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.queue.util.ScCoreComponent;
import com.sconnect.server.common.data.User;
import com.sconnect.server.common.data.id.CustomerId;
import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.common.data.id.UserId;
import com.sconnect.server.common.data.security.Authority;
import com.sconnect.server.dao.user.UserService;
import com.sconnect.server.service.security.model.SecurityUser;
import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.config.SimulationReplicaDiscovery;
import com.sconnect.server.simulation.dao.SimulationRepository;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorCode;
import com.sconnect.server.simulation.model.CoreSimulationException;
import com.sconnect.server.simulation.service.SimulationInternalClient.ReplicaMetricsSnapshot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Sprint 3 PBI-13 & PBI-14 operational aggregation, role governance and structured security audit service.
 *
 * <ul>
 *   <li>Aggregates per-replica health, active threads, queued tasks, heap memory and recent-50 P95 duration
 *       for {@code TENANT_ADMIN} / {@code SYS_ADMIN}.</li>
 *   <li>Grants/revokes {@code SIMULATION_ENGINEER} and handles tenant assignment via {@code core/dao}
 *       {@link UserService}, notifying {@link SimulationLiveRoleService} for immediate enforcement.</li>
 *   <li>Maintains a bounded in-memory audit ring alongside structured {@code SIMULATION_OPS_AUDIT} logging
 *       (never logging JWTs, passwords, internal tokens, connection strings or stack traces).</li>
 * </ul>
 */
@ScCoreComponent
@Service
public class SimulationOpsAndGovernanceService {

    public static final int P95_WINDOW_SIZE = 50;
    private static final int MAX_AUDIT_ENTRIES = 500;
    private static final Logger OPS_AUDIT_LOG = LoggerFactory.getLogger("SIMULATION_OPS_AUDIT");

    private final CoreSimulationProperties properties;
    private final SimulationInternalClient internalClient;
    private final SimulationRepository repository;
    private final UserService userService;
    private final SimulationLiveRoleService liveRoleService;
    private final SimulationSharedAuthorityStore sharedStore;
    private final boolean clusterMode;
    private final Deque<AuditRecord> auditRing = new ConcurrentLinkedDeque<>();
    private final Map<UUID, CustomerId> priorCustomerIds = new ConcurrentHashMap<>();

    public SimulationOpsAndGovernanceService(CoreSimulationProperties properties,
                                             SimulationInternalClient internalClient,
                                             SimulationRepository repository,
                                             UserService userService,
                                             SimulationLiveRoleService liveRoleService) {
        this(properties, internalClient, repository, userService, liveRoleService,
                new SimulationSharedAuthorityStore(), new SimulationReplicaDiscovery());
    }

    public SimulationOpsAndGovernanceService(CoreSimulationProperties properties,
                                             SimulationInternalClient internalClient,
                                             SimulationRepository repository,
                                             UserService userService,
                                             SimulationLiveRoleService liveRoleService,
                                             SimulationSharedAuthorityStore sharedStore,
                                             SimulationReplicaDiscovery discovery) {
        this.properties = properties;
        this.internalClient = internalClient;
        this.repository = repository;
        this.userService = userService;
        this.liveRoleService = liveRoleService;
        this.sharedStore = sharedStore == null ? new SimulationSharedAuthorityStore() : sharedStore;
        this.clusterMode = discovery != null && discovery.isClusterEnabled();
    }

    @Autowired
    public SimulationOpsAndGovernanceService(CoreSimulationProperties properties,
                                             SimulationInternalClient internalClient,
                                             SimulationRepository repository,
                                             UserService userService,
                                             SimulationLiveRoleService liveRoleService,
                                             SimulationSharedAuthorityStore sharedStore) {
        this(properties, internalClient, repository, userService, liveRoleService, sharedStore, new SimulationReplicaDiscovery());
    }

    public record AuditRecord(
            String id,
            String action,
            String operatorId,
            String operatorTenantId,
            String targetUserId,
            String targetTenantId,
            String result,
            String reasonCode,
            String traceId,
            String occurredAt,
            Map<String, Object> metadata) {
    }

    public record ReplicaOpsView(
            String replicaId,
            String name,
            String status,
            String kluStatus,
            Integer activeThreads,
            Integer queuedTasks,
            Long p95DurationMs,
            int p95SampleCount,
            Long heapUsedBytes,
            Long heapMaxBytes,
            boolean stale,
            String sampledAt) {
    }

    public record SimulationOpsResponse(
            String serviceVersion,
            boolean degraded,
            boolean rateLimitEnabled,
            int healthyReplicas,
            int totalReplicas,
            int maxConcurrentPerReplica,
            int queueCapacityPerReplica,
            long capacity,
            long inFlight,
            Long p95DurationMs,
            int p95SampleCount,
            String sampledAt,
            List<ReplicaOpsView> replicas) {
    }

    public record RoleGovernanceResponse(
            String userId,
            String tenantId,
            String role,
            String action,
            String authority,
            String traceId,
            String occurredAt) {
    }

    /**
     * PBI-13 / AC-13-7..13-10: returns per-replica health, active threads, queued tasks, P95 duration
     * (last 50 terminal tasks) and JVM heap memory.
     */
    public SimulationOpsResponse getOpsSnapshot(SecurityUser actor, String traceId) {
        assertAdmin(actor);
        UUID scopeTenant = actor.getAuthority() == Authority.SYS_ADMIN ? null : tenantUuid(actor);
        List<Long> recentDurations = repository.listRecentTerminalDurations(scopeTenant, P95_WINDOW_SIZE);
        Long p95 = computeP95(recentDurations);
        int sampleCount = recentDurations.size();

        List<ReplicaMetricsSnapshot> rawSnapshots = internalClient.scrapeReplicaMetrics();
        List<ReplicaOpsView> views = new ArrayList<>(rawSnapshots.size());
        int healthy = 0;
        for (ReplicaMetricsSnapshot snap : rawSnapshots) {
            boolean up = "UP".equalsIgnoreCase(snap.status());
            if (up) {
                healthy++;
            }
            views.add(new ReplicaOpsView(
                    snap.replicaId(),
                    snap.replicaId(),
                    up ? "UP" : "DOWN",
                    snap.kluStatus(),
                    up ? snap.activeThreads() : null,
                    up ? snap.queuedTasks() : null,
                    up ? p95 : null,
                    sampleCount,
                    up ? snap.heapUsedBytes() : null,
                    up ? snap.heapMaxBytes() : null,
                    !up,
                    snap.sampledAt()));
        }
        long perReplicaCap = (long) properties.getMaxConcurrent() + properties.getQueueCapacity();
        long capacity = (long) healthy * perReplicaCap;
        long inFlight = repository.countGlobalActiveTasks();
        boolean degraded = healthy == 0;
        if (degraded) {
            recordAudit("SIMULATION_OPS_DEGRADED", actor, null,
                    scopeTenant == null ? null : scopeTenant.toString(),
                    "DEGRADED", SimulationErrorCode.SERVICE_UNAVAILABLE.getCode(), traceId,
                    Map.of("healthyReplicas", 0, "totalReplicas", views.size()));
        }
        return new SimulationOpsResponse(
                "4.4.4",
                degraded,
                properties.isRateLimitEnabled(),
                healthy,
                views.size(),
                properties.getMaxConcurrent(),
                properties.getQueueCapacity(),
                capacity,
                inFlight,
                p95,
                sampleCount,
                Instant.now().toString(),
                List.copyOf(views));
    }

    /**
     * PBI-13 / AC-13-1, AC-13-2, AC-13-5: grants {@code SIMULATION_ENGINEER} to target user.
     */
    public RoleGovernanceResponse grantSimulationEngineer(SecurityUser actor, UUID targetUserId, String traceId) {
        return updateSimulationRole(actor, targetUserId, true, traceId);
    }

    /**
     * PBI-13 / AC-13-3, AC-13-4, AC-13-5: revokes {@code SIMULATION_ENGINEER} from target user (idempotent).
     */
    public RoleGovernanceResponse revokeSimulationEngineer(SecurityUser actor, UUID targetUserId, String traceId) {
        return updateSimulationRole(actor, targetUserId, false, traceId);
    }

    /**
     * PBI-13 / AC-13-1, AC-13-5: tenant reassignment (SYS_ADMIN only; TENANT_ADMIN cross-tenant -> 403 SIM-403-002).
     */
    public RoleGovernanceResponse updateUserTenant(SecurityUser actor,
                                                   UUID targetUserId,
                                                   UUID newTenantId,
                                                   String traceId) {
        assertAdmin(actor);
        if (newTenantId == null) {
            throw CoreSimulationException.badRequest("tenantId is required", "tenantId", null, "UUID");
        }
        if (actor.getAuthority() != Authority.SYS_ADMIN) {
            recordAudit("ROLE_TENANT_UPDATE", actor, targetUserId.toString(), newTenantId.toString(),
                    "DENIED", SimulationErrorCode.TENANT_ACCESS_DENIED.getCode(), traceId, Map.of());
            throw CoreSimulationException.forbiddenTenant();
        }
        User target = userService.findUserById(TenantId.SYS_TENANT_ID, new UserId(targetUserId));
        if (target == null) {
            recordAudit("ROLE_TENANT_UPDATE", actor, targetUserId.toString(), newTenantId.toString(),
                    "NOT_FOUND", SimulationErrorCode.MODEL_NOT_FOUND.getCode(), traceId, Map.of());
            throw new CoreSimulationException(SimulationErrorCode.INVALID_ARGUMENT,
                    "Target user not found", Map.of("field", "userId"));
        }
        target.setTenantId(TenantId.fromUUID(newTenantId));
        // Bypass UserDataValidator.validateUpdate which blocks tenantId changes on existing users
        // (same pattern as UserServiceImpl.changeOwner).
        User saved = userService.saveUser(TenantId.SYS_TENANT_ID, target, false);
        liveRoleService.recordAuthorityChange(targetUserId, saved.getAuthority());
        String now = Instant.now().toString();
        recordAudit("ROLE_TENANT_UPDATE", actor, targetUserId.toString(), newTenantId.toString(),
                "SUCCEEDED", null, traceId, Map.of("authority", saved.getAuthority().name()));
        return new RoleGovernanceResponse(
                targetUserId.toString(),
                newTenantId.toString(),
                Authority.SIMULATION_ENGINEER.name(),
                "TENANT_UPDATED",
                saved.getAuthority().name(),
                safeTraceId(traceId),
                now);
    }

    private RoleGovernanceResponse updateSimulationRole(SecurityUser actor,
                                                        UUID targetUserId,
                                                        boolean grant,
                                                        String traceId) {
        assertAdmin(actor);
        String action = grant ? "ROLE_GRANT_SIMULATION_ENGINEER" : "ROLE_REVOKE_SIMULATION_ENGINEER";
        UUID actorTenantId = tenantUuid(actor);
        User target = userService.findUserById(TenantId.SYS_TENANT_ID, new UserId(targetUserId));

        if (actor.getAuthority() == Authority.TENANT_ADMIN) {
            UUID targetTenant = target == null || target.getTenantId() == null ? null : target.getTenantId().getId();
            if (target == null || targetTenant == null || !targetTenant.equals(actorTenantId)) {
                // AC-13-5: never leak whether a user exists in another tenant
                recordAudit(action, actor, targetUserId.toString(),
                        targetTenant == null ? "UNKNOWN" : targetTenant.toString(),
                        "DENIED", SimulationErrorCode.TENANT_ACCESS_DENIED.getCode(), traceId, Map.of());
                throw CoreSimulationException.forbiddenTenant();
            }
        } else if (target == null) {
            recordAudit(action, actor, targetUserId.toString(), null,
                    "DENIED", SimulationErrorCode.INVALID_ARGUMENT.getCode(), traceId, Map.of());
            throw CoreSimulationException.badRequest("Target user not found", "userId", targetUserId, "existing user UUID");
        }

        UUID targetTenantId = target.getTenantId() == null ? null : target.getTenantId().getId();
        Authority desired = grant ? Authority.SIMULATION_ENGINEER : Authority.CUSTOMER_USER;
        if (grant) {
            if (target.getCustomerId() != null && !target.getCustomerId().isNullUid()) {
                if (clusterMode) {
                    // AC-21-2: cluster mode keeps prior customer in shared sim-redis, never node-local map.
                    sharedStore.recordPriorCustomer(targetUserId, target.getCustomerId());
                } else {
                    priorCustomerIds.put(targetUserId, target.getCustomerId());
                }
            }
            target.setAuthority(Authority.SIMULATION_ENGINEER);
            target.setCustomerId(new CustomerId(TenantId.NULL_UUID));
            // Bypass UserDataValidator.validateUpdate which forbids authority/customerId changes on existing users
            // (same pattern as UserServiceImpl.changeOwner).
            userService.saveUser(target.getTenantId(), target, false);
        } else if (target.getAuthority() == Authority.SIMULATION_ENGINEER) {
            target.setAuthority(Authority.CUSTOMER_USER);
            CustomerId priorCustomer = clusterMode
                    ? sharedStore.consumePriorCustomer(targetUserId).orElse(null)
                    : priorCustomerIds.remove(targetUserId);
            if (priorCustomer != null) {
                target.setCustomerId(priorCustomer);
            }
            userService.saveUser(target.getTenantId(), target, false);
        }
        // Always record live override immediately (also makes repeated revoke idempotent)
        liveRoleService.recordAuthorityChange(targetUserId, desired);

        String now = Instant.now().toString();
        String tid = safeTraceId(traceId);
        recordAudit(action, actor, targetUserId.toString(),
                targetTenantId == null ? null : targetTenantId.toString(),
                "SUCCEEDED", null, tid, Map.of("authority", desired.name()));
        return new RoleGovernanceResponse(
                targetUserId.toString(),
                targetTenantId == null ? null : targetTenantId.toString(),
                Authority.SIMULATION_ENGINEER.name(),
                grant ? "GRANTED" : "REVOKED",
                desired.name(),
                tid,
                now);
    }

    public List<AuditRecord> listAuditRecords(SecurityUser actor, String actionFilter, int limit) {
        assertAdmin(actor);
        int safeLimit = Math.max(1, Math.min(limit, 200));
        UUID actorTenant = actor.getAuthority() == Authority.SYS_ADMIN ? null : tenantUuid(actor);
        List<AuditRecord> result = new ArrayList<>();
        for (AuditRecord rec : auditRing) {
            if (actorTenant != null) {
                String t = actorTenant.toString();
                if (!t.equals(rec.operatorTenantId()) && !t.equals(rec.targetTenantId())) {
                    continue;
                }
            }
            if (actionFilter != null && !actionFilter.isBlank()
                    && !rec.action().toUpperCase().contains(actionFilter.trim().toUpperCase())) {
                continue;
            }
            result.add(rec);
            if (result.size() >= safeLimit) {
                break;
            }
        }
        return result;
    }

    /**
     * Records a structured ops/security/rate-limit/degradation audit record (AC-14-12 / AC-17-9).
     */
    public void recordSystemEvent(String action,
                                  UUID operatorId,
                                  UUID tenantId,
                                  String targetId,
                                  String result,
                                  String reasonCode,
                                  String traceId,
                                  Map<String, Object> metadata) {
        AuditRecord record = new AuditRecord(
                UUID.randomUUID().toString(),
                action,
                operatorId == null ? "system" : operatorId.toString(),
                tenantId == null ? null : tenantId.toString(),
                targetId,
                tenantId == null ? null : tenantId.toString(),
                result,
                reasonCode,
                safeTraceId(traceId),
                Instant.now().toString(),
                metadata == null ? Map.of() : Map.copyOf(metadata));
        appendAudit(record);
    }

    private void recordAudit(String action,
                             SecurityUser actor,
                             String targetUserId,
                             String targetTenantId,
                             String result,
                             String reasonCode,
                             String traceId,
                             Map<String, Object> metadata) {
        UUID opId = actor == null || actor.getId() == null ? null : actor.getId().getId();
        UUID opTenant = tenantUuid(actor);
        AuditRecord record = new AuditRecord(
                UUID.randomUUID().toString(),
                action,
                opId == null ? "system" : opId.toString(),
                opTenant == null ? null : opTenant.toString(),
                targetUserId,
                targetTenantId,
                result,
                reasonCode,
                safeTraceId(traceId),
                Instant.now().toString(),
                metadata == null ? Map.of() : Map.copyOf(metadata));
        appendAudit(record);
    }

    private void appendAudit(AuditRecord record) {
        auditRing.addFirst(record);
        while (auditRing.size() > MAX_AUDIT_ENTRIES) {
            auditRing.pollLast();
        }
        Map<String, Object> logPayload = new LinkedHashMap<>();
        logPayload.put("event", record.action());
        logPayload.put("operatorId", record.operatorId());
        logPayload.put("operatorTenantId", record.operatorTenantId());
        logPayload.put("targetUserId", record.targetUserId());
        logPayload.put("targetTenantId", record.targetTenantId());
        logPayload.put("result", record.result());
        if (record.reasonCode() != null) {
            logPayload.put("reasonCode", record.reasonCode());
        }
        logPayload.put("traceId", record.traceId());
        logPayload.put("occurredAt", record.occurredAt());
        if (!record.metadata().isEmpty()) {
            logPayload.put("metadata", record.metadata());
        }
        OPS_AUDIT_LOG.info("{}", logPayload);
    }

    /**
     * Exact P95 over ascending non-null {@code durationMs} samples (nearest-rank ceiling of 0.95 * n).
     */
    public static Long computeP95(List<Long> samples) {
        if (samples == null || samples.isEmpty()) {
            return null;
        }
        List<Long> sorted = new ArrayList<>(samples);
        Collections.sort(sorted);
        int idx = (int) Math.ceil(0.95 * sorted.size()) - 1;
        idx = Math.max(0, Math.min(idx, sorted.size() - 1));
        return sorted.get(idx);
    }

    private static void assertAdmin(SecurityUser actor) {
        if (actor == null) {
            throw CoreSimulationException.unauthenticated();
        }
        Authority auth = actor.getAuthority();
        if (auth != Authority.TENANT_ADMIN && auth != Authority.SYS_ADMIN) {
            throw CoreSimulationException.forbiddenRole();
        }
    }

    private static UUID tenantUuid(SecurityUser user) {
        if (user == null || user.getTenantId() == null) {
            return null;
        }
        return user.getTenantId().getId();
    }

    private static String safeTraceId(String traceId) {
        return traceId == null || traceId.isBlank() ? UUID.randomUUID().toString() : traceId;
    }
}
