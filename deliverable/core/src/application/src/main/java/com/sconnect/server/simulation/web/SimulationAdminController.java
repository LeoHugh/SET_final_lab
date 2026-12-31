// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.web;

import com.sconnect.server.queue.util.ScCoreComponent;
import com.fasterxml.jackson.databind.JsonNode;
import com.sconnect.server.service.security.model.SecurityUser;
import com.sconnect.server.simulation.model.CoreSimulationException;
import com.sconnect.server.simulation.service.SimulationOpsAndGovernanceService;
import com.sconnect.server.simulation.service.SimulationOpsAndGovernanceService.AuditRecord;
import com.sconnect.server.simulation.service.SimulationOpsAndGovernanceService.RoleGovernanceResponse;
import com.sconnect.server.simulation.service.SimulationOpsAndGovernanceService.SimulationOpsResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Sprint 3 PBI-13 admin endpoints under {@code /api/admin/**}:
 * <ul>
 *   <li>{@code GET /api/admin/simulation/ops} (alias {@code /metrics}): per-replica health, threads, queue, P95, heap.</li>
 *   <li>{@code GET /api/admin/simulation/audit}: structured security, governance, rate-limit and degradation audit trail.</li>
 *   <li>{@code POST /api/admin/users/{userId}/roles/SIMULATION_ENGINEER}: grant role.</li>
 *   <li>{@code DELETE /api/admin/users/{userId}/roles/SIMULATION_ENGINEER}: revoke role immediately.</li>
 *   <li>{@code PUT /api/admin/users/{userId}/tenant}: reassign tenant (SYS_ADMIN only).</li>
 * </ul>
 */
@ScCoreComponent
@RestController
@RequestMapping("/api/admin")
public class SimulationAdminController {

    private static final String ADMIN_ROLES = "hasAnyAuthority('TENANT_ADMIN', 'SYS_ADMIN')";
    private static final String TRACE_HEADER = "X-Trace-Id";

    private final SimulationOpsAndGovernanceService opsService;

    public SimulationAdminController(SimulationOpsAndGovernanceService opsService) {
        this.opsService = opsService;
    }

    @PreAuthorize(ADMIN_ROLES)
    @GetMapping({"/simulation/ops", "/simulation/metrics"})
    public SimulationOpsResponse getSimulationOps(HttpServletRequest request) {
        return opsService.getOpsSnapshot(currentUser(), traceId(request));
    }

    @PreAuthorize(ADMIN_ROLES)
    @GetMapping("/simulation/audit")
    public Map<String, Object> getSimulationAudit(@RequestParam(value = "action", required = false) String action,
                                                  @RequestParam(value = "limit", defaultValue = "50") int limit) {
        List<AuditRecord> items = opsService.listAuditRecords(currentUser(), action, limit);
        return Map.of("items", items, "total", items.size());
    }

    @PreAuthorize(ADMIN_ROLES)
    @PostMapping("/users/{userId}/roles/SIMULATION_ENGINEER")
    public RoleGovernanceResponse grantSimulationEngineer(@PathVariable("userId") UUID userId,
                                                          HttpServletRequest request) {
        return opsService.grantSimulationEngineer(currentUser(), userId, traceId(request));
    }

    @PreAuthorize(ADMIN_ROLES)
    @DeleteMapping("/users/{userId}/roles/SIMULATION_ENGINEER")
    public RoleGovernanceResponse revokeSimulationEngineer(@PathVariable("userId") UUID userId,
                                                           HttpServletRequest request) {
        return opsService.revokeSimulationEngineer(currentUser(), userId, traceId(request));
    }

    @PreAuthorize(ADMIN_ROLES)
    @PutMapping("/users/{userId}/tenant")
    public RoleGovernanceResponse updateUserTenant(@PathVariable("userId") UUID userId,
                                                   @RequestBody(required = false) JsonNode body,
                                                   HttpServletRequest request) {
        UUID newTenantId = null;
        if (body != null && body.has("tenantId") && body.get("tenantId").isTextual()) {
            try {
                newTenantId = UUID.fromString(body.get("tenantId").asText());
            } catch (IllegalArgumentException e) {
                throw CoreSimulationException.badRequest("tenantId must be a valid UUID",
                        "tenantId", body.get("tenantId").asText(), "UUID");
            }
        }
        return opsService.updateUserTenant(currentUser(), userId, newTenantId, traceId(request));
    }

    private static SecurityUser currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof SecurityUser user) {
            return user;
        }
        throw CoreSimulationException.unauthenticated();
    }

    private static String traceId(HttpServletRequest request) {
        String header = request == null ? null : request.getHeader(TRACE_HEADER);
        return header == null || header.isBlank() ? UUID.randomUUID().toString() : header;
    }
}
