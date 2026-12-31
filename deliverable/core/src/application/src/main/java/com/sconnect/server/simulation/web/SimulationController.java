// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.web;

import com.sconnect.server.queue.util.ScCoreComponent;
import com.fasterxml.jackson.databind.JsonNode;
import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.common.data.id.UserId;
import com.sconnect.server.service.security.model.SecurityUser;
import com.sconnect.server.simulation.model.CoreSimulationContracts.BuiltInCaseDescriptor;
import com.sconnect.server.simulation.model.CoreSimulationContracts.CancelResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.Features;
import com.sconnect.server.simulation.model.CoreSimulationContracts.GridModelPageResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.GridModelResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationResult;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskPageResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskStatusView;
import com.sconnect.server.simulation.model.CoreSimulationException;
import com.sconnect.server.simulation.service.SimulationLiveRoleService;
import com.sconnect.server.simulation.service.SimulationOrchestrationService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

/**
 * 12 frozen {@code /api/simulation/**} paths / 15 operations (openapi-simulation v1.0).
 * Write operations are restricted to {@code SIMULATION_ENGINEER}; read, cancel and diagram
 * operations also allow {@code TENANT_ADMIN}/{@code SYS_ADMIN}; {@code CUSTOMER_USER} is denied.
 */
@ScCoreComponent
@RestController
@RequestMapping("/api/simulation")
public class SimulationController {

    private static final String READ_ROLES =
            "hasAnyAuthority('SIMULATION_ENGINEER', 'TENANT_ADMIN', 'SYS_ADMIN')";
    private static final String WRITE_ROLE = "hasAuthority('SIMULATION_ENGINEER')";
    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    private static final String TRACE_HEADER = "X-Trace-Id";
    private static final String SVG_CONTENT_TYPE = "image/svg+xml; charset=UTF-8";

    private final SimulationOrchestrationService orchestrationService;
    private final SimulationLiveRoleService liveRoleService;

    public SimulationController(SimulationOrchestrationService orchestrationService) {
        this(orchestrationService, (SimulationLiveRoleService) null);
    }

    @Autowired
    public SimulationController(SimulationOrchestrationService orchestrationService,
                                ObjectProvider<SimulationLiveRoleService> liveRoleServiceProvider) {
        this(orchestrationService, liveRoleServiceProvider == null ? null : liveRoleServiceProvider.getIfAvailable());
    }

    public SimulationController(SimulationOrchestrationService orchestrationService,
                                SimulationLiveRoleService liveRoleService) {
        this.orchestrationService = orchestrationService;
        this.liveRoleService = liveRoleService;
    }

    // --- features (read) ---

    @PreAuthorize(READ_ROLES)
    @GetMapping("/features")
    public Features getFeatures() {
        requireReadUser();
        return orchestrationService.getFeatures();
    }

    // --- built-in models (read, write, read) ---

    @PreAuthorize(READ_ROLES)
    @GetMapping("/models/built-in")
    public List<BuiltInCaseDescriptor> listBuiltInCases() {
        requireReadUser();
        return orchestrationService.listBuiltInCases();
    }

    @PreAuthorize(READ_ROLES)
    @GetMapping("/models/built-in/{caseCode}/xiidm")
    public ResponseEntity<byte[]> getBuiltInXiidm(@PathVariable String caseCode) {
        requireReadUser();
        byte[] xiidm = orchestrationService.getBuiltInXiidm(caseCode);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_XML).body(xiidm);
    }

    @PreAuthorize(WRITE_ROLE)
    @PostMapping("/models/built-in/{caseCode}/instantiate")
    @ResponseStatus(HttpStatus.CREATED)
    public GridModelResponse instantiateBuiltIn(@PathVariable String caseCode) {
        SecurityUser user = requireWriteUser();
        return orchestrationService.instantiateBuiltIn(tenantId(user), userId(user), caseCode);
    }

    // --- model registry (write upload 501, read page/get, write delete) ---

    @PreAuthorize(WRITE_ROLE)
    @PostMapping(value = "/models", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public GridModelResponse uploadModel(@RequestParam(value = "file", required = false) MultipartFile file,
                                         @RequestParam(value = "name", required = false) String name) {
        SecurityUser user = requireWriteUser();
        return orchestrationService.uploadModel(user, file, name);
    }

    @PreAuthorize(READ_ROLES)
    @GetMapping("/models")
    public GridModelPageResponse listModels(@RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "20") int size,
                                            @RequestParam(required = false) String sourceType,
                                            @RequestParam(required = false) String format,
                                            @RequestParam(defaultValue = "false") boolean includeDeleted) {
        return orchestrationService.listModels(tenantId(requireReadUser()), page, size, sourceType, format, includeDeleted);
    }

    @PreAuthorize(READ_ROLES)
    @GetMapping("/models/{modelId}")
    public GridModelResponse getModel(@PathVariable UUID modelId) {
        return orchestrationService.getModel(tenantId(requireReadUser()), modelId);
    }

    @PreAuthorize(WRITE_ROLE)
    @DeleteMapping("/models/{modelId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteModel(@PathVariable UUID modelId) {
        orchestrationService.deleteModel(tenantId(requireWriteUser()), modelId);
    }

    // --- tasks (write submit, read page/get/status, read cancel 501, read result, read diagram 501) ---

    @PreAuthorize(WRITE_ROLE)
    @PostMapping("/tasks")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public SimulationTaskResponse submitTask(@RequestBody(required = false) JsonNode body, HttpServletRequest request) {
        SecurityUser user = requireWriteUser();
        String idempotencyKey = request == null ? null : request.getHeader(IDEMPOTENCY_HEADER);
        return orchestrationService.submitTask(tenantId(user), userId(user), body, traceId(request), idempotencyKey);
    }

    @PreAuthorize(READ_ROLES)
    @GetMapping("/tasks")
    public SimulationTaskPageResponse listTasks(@RequestParam(value = "page", defaultValue = "0") int page,
                                                @RequestParam(value = "size", defaultValue = "20") int size,
                                                @RequestParam(value = "status", required = false) String status,
                                                @RequestParam(value = "modelId", required = false) UUID modelId,
                                                @RequestParam(value = "taskType", required = false) String taskType,
                                                @RequestParam(value = "createdFrom", required = false) String createdFrom,
                                                @RequestParam(value = "createdTo", required = false) String createdTo) {
        return orchestrationService.listTasks(tenantId(requireReadUser()), page, size, status, modelId,
                taskType, createdFrom, createdTo);
    }

    @PreAuthorize(READ_ROLES)
    @GetMapping("/tasks/{taskId}")
    public SimulationTaskResponse getTask(@PathVariable UUID taskId) {
        return orchestrationService.getTask(tenantId(requireReadUser()), taskId);
    }

    @PreAuthorize(READ_ROLES)
    @GetMapping("/tasks/{taskId}/status")
    public SimulationTaskStatusView getTaskStatus(@PathVariable UUID taskId) {
        return orchestrationService.getTaskStatus(tenantId(requireReadUser()), taskId);
    }

    @PreAuthorize(READ_ROLES)
    @PostMapping("/tasks/{taskId}/cancel")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public SimulationTaskResponse cancelTask(@PathVariable("taskId") UUID taskId) {
        return orchestrationService.cancelTask(requireReadUser(), taskId);
    }

    @PreAuthorize(READ_ROLES)
    @GetMapping("/tasks/{taskId}/result")
    public SimulationResult getTaskResult(@PathVariable UUID taskId) {
        return orchestrationService.getTaskResult(tenantId(requireReadUser()), taskId);
    }

    @PreAuthorize(READ_ROLES)
    @GetMapping("/tasks/{taskId}/diagram")
    public ResponseEntity<byte[]> getTaskDiagram(@PathVariable("taskId") UUID taskId,
                                                 @RequestParam(value = "type", required = false) String type) {
        SecurityUser user = requireReadUser();
        byte[] svg = orchestrationService.getTaskDiagram(user, taskId, type);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, SVG_CONTENT_TYPE)
                .body(svg);
    }

    // --- security helpers ---

    private SecurityUser requireReadUser() {
        SecurityUser user = currentUser();
        if (liveRoleService != null) {
            liveRoleService.assertCanReadSimulation(user);
        }
        return user;
    }

    private SecurityUser requireWriteUser() {
        SecurityUser user = currentUser();
        if (liveRoleService != null) {
            liveRoleService.assertCanWriteSimulation(user);
        }
        return user;
    }

    private static SecurityUser currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof SecurityUser user) {
            return user;
        }
        throw CoreSimulationException.unauthenticated();
    }

    private static UUID tenantId(SecurityUser user) {
        TenantId tenantId = user.getTenantId();
        return tenantId == null ? null : tenantId.getId();
    }

    private static UUID userId(SecurityUser user) {
        UserId id = user.getId();
        return id == null ? null : id.getId();
    }

    private static String traceId(HttpServletRequest request) {
        String header = request == null ? null : request.getHeader(TRACE_HEADER);
        return header == null || header.isBlank() ? UUID.randomUUID().toString() : header;
    }
}
