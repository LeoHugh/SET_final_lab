// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation;

import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.common.data.id.UserId;
import com.sconnect.server.service.security.model.SecurityUser;
import com.sconnect.server.simulation.model.CoreSimulationContracts.GridModelResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorCode;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskPageResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskStatus;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskType;
import com.sconnect.server.simulation.model.CoreSimulationException;
import com.sconnect.server.simulation.service.SimulationOrchestrationService;
import com.sconnect.server.simulation.web.SimulationController;
import com.sconnect.server.simulation.web.SimulationExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SimulationControllerTest {

    private static final Set<String> WRITE_METHODS = Set.of(
            "instantiateBuiltIn", "uploadModel", "deleteModel", "submitTask"
    );
    private static final Set<String> READ_OR_OPS_METHODS = Set.of(
            "getFeatures", "listBuiltInCases", "getBuiltInXiidm",
            "listModels", "getModel",
            "listTasks", "getTask", "getTaskStatus", "cancelTask", "getTaskResult", "getTaskDiagram"
    );

    @Test
    void preAuthorizeAnnotationsEnforceFourRoleMatrixAndBlockCustomerUser() {
        int checked = 0;
        for (Method m : SimulationController.class.getDeclaredMethods()) {
            PreAuthorize ann = m.getAnnotation(PreAuthorize.class);
            if (WRITE_METHODS.contains(m.getName())) {
                assertThat(ann).as(m.getName()).isNotNull();
                assertThat(ann.value()).contains("SIMULATION_ENGINEER");
                assertThat(ann.value()).doesNotContain("CUSTOMER_USER", "TENANT_ADMIN", "SYS_ADMIN");
                checked++;
            } else if (READ_OR_OPS_METHODS.contains(m.getName())) {
                assertThat(ann).as(m.getName()).isNotNull();
                assertThat(ann.value()).contains("SIMULATION_ENGINEER", "TENANT_ADMIN", "SYS_ADMIN");
                assertThat(ann.value()).doesNotContain("CUSTOMER_USER");
                checked++;
            }
        }
        assertThat(checked).isEqualTo(WRITE_METHODS.size() + READ_OR_OPS_METHODS.size());
    }

    @Test
    void submitTaskReturns202AcceptedAndInstantiateReturns201Created() throws Exception {
        Method submit = SimulationController.class.getDeclaredMethod("submitTask",
                com.fasterxml.jackson.databind.JsonNode.class, jakarta.servlet.http.HttpServletRequest.class);
        assertThat(submit.getAnnotation(ResponseStatus.class).value()).isEqualTo(HttpStatus.ACCEPTED);

        Method inst = SimulationController.class.getDeclaredMethod("instantiateBuiltIn", String.class);
        assertThat(inst.getAnnotation(ResponseStatus.class).value()).isEqualTo(HttpStatus.CREATED);

        Method del = SimulationController.class.getDeclaredMethod("deleteModel", java.util.UUID.class);
        assertThat(del.getAnnotation(ResponseStatus.class).value()).isEqualTo(HttpStatus.NO_CONTENT);
    }

    @Test
    void exceptionHandlerEmitsSevenFieldEnvelopeWithoutStackOrPathLeak() {
        SimulationExceptionHandler handler = new SimulationExceptionHandler();
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/simulation/tasks");
        req.addHeader("X-Trace-Id", "trace-test-001");

        ResponseEntity<SimulationErrorResponse> r403 = handler.handleAccessDenied(new AccessDeniedException("denied"), req);
        assertThat(r403.getStatusCode().value()).isEqualTo(403);
        assertThat(r403.getBody()).isNotNull();
        assertThat(r403.getBody().simulationErrorCode().getCode()).isEqualTo("SIM-403-001");
        assertThat(com.sconnect.common.util.JacksonUtil.toString(r403.getBody())).contains("\"simulationErrorCode\":\"SIM-403-001\"");
        assertThat(r403.getBody().traceId()).isEqualTo("trace-test-001");
        assertThat(r403.getBody().details()).isNotNull();

        ResponseEntity<SimulationErrorResponse> r501 = handler.handleSimulationException(
                CoreSimulationException.featureNotAvailable("N1_SECURITY_ANALYSIS"), req);
        assertThat(r501.getStatusCode().value()).isEqualTo(501);
        assertThat(r501.getBody().simulationErrorCode().getCode()).isEqualTo("SIM-501-001");

        ResponseEntity<SimulationErrorResponse> r500 = handler.handleUnexpected(
                new RuntimeException("/secret/internal/path stacktrace"), req);
        assertThat(r500.getStatusCode().value()).isEqualTo(500);
        assertThat(r500.getBody().simulationErrorCode().getCode()).isEqualTo("SIM-500-001");
        assertThat(r500.getBody().message()).doesNotContain("/secret/internal/path");
        assertThat(r500.getBody().details()).isEqualTo(Map.of());
    }

    @Test
    void errorCodeEnumCoversAllFrozenCodes() {
        assertThat(SimulationErrorCode.values()).hasSize(19);
    }

    @Test
    void uploadModelIsMultipartCreatedEndpointWithOptionalFileAndName() throws Exception {
        Method upload = SimulationController.class.getDeclaredMethod("uploadModel",
                MultipartFile.class, String.class);
        assertThat(upload.getAnnotation(ResponseStatus.class).value()).isEqualTo(HttpStatus.CREATED);
        PostMapping post = upload.getAnnotation(PostMapping.class);
        assertThat(post).isNotNull();
        assertThat(post.value()).contains("/models");
        assertThat(post.consumes()).containsExactly(MediaType.MULTIPART_FORM_DATA_VALUE);
        PreAuthorize preAuthorize = upload.getAnnotation(PreAuthorize.class);
        assertThat(preAuthorize).isNotNull();
        assertThat(preAuthorize.value()).contains("SIMULATION_ENGINEER")
                .doesNotContain("TENANT_ADMIN", "SYS_ADMIN", "CUSTOMER_USER");

        Parameter[] parameters = upload.getParameters();
        RequestParam fileParam = parameters[0].getAnnotation(RequestParam.class);
        assertThat(fileParam.value()).isEqualTo("file");
        assertThat(fileParam.required()).isFalse();
        RequestParam nameParam = parameters[1].getAnnotation(RequestParam.class);
        assertThat(nameParam.value()).isEqualTo("name");
        assertThat(nameParam.required()).isFalse();
    }

    @Test
    void uploadModelDelegatesToOrchestrationWithCurrentUserFileAndName() {
        SimulationOrchestrationService service = mock(SimulationOrchestrationService.class);
        SimulationController controller = new SimulationController(service);
        UUID tenantId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID userId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        SecurityUser user = new SecurityUser(new UserId(userId));
        user.setTenantId(TenantId.fromUUID(tenantId));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
        MockMultipartFile file = new MockMultipartFile("file", "grid.xiidm", "application/xml",
                "<network/>".getBytes());
        GridModelResponse expected = new GridModelResponse("model-id", tenantId.toString(), "Grid",
                com.sconnect.server.simulation.model.CoreSimulationContracts.ModelSourceType.UPLOAD,
                null, com.sconnect.server.simulation.model.CoreSimulationContracts.ModelFormat.XIIDM,
                "simulation/models/key/model.xiidm", "a".repeat(64), 10L, 1, 0, 0, false,
                "2026-12-23T00:00:00Z");
        when(service.uploadModel(any(), eq(file), eq("Grid"))).thenReturn(expected);
        try {
            GridModelResponse response = controller.uploadModel(file, "Grid");
            assertThat(response).isEqualTo(expected);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void exceptionHandlerMapsMultipartFailuresToFrozenCodesAndSevenFieldEnvelope() {
        SimulationExceptionHandler handler = new SimulationExceptionHandler();
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/simulation/models");
        req.addHeader("X-Trace-Id", "trace-upload-001");

        ResponseEntity<SimulationErrorResponse> tooLarge = handler.handleMaxUploadSizeExceeded(
                new MaxUploadSizeExceededException(20971521L), req);
        assertThat(tooLarge.getStatusCode().value()).isEqualTo(400);
        assertThat(tooLarge.getBody()).isNotNull();
        assertThat(tooLarge.getBody().simulationErrorCode().getCode()).isEqualTo("SIM-400-004");
        assertThat(tooLarge.getBody().traceId()).isEqualTo("trace-upload-001");

        ResponseEntity<SimulationErrorResponse> missingPart = handler.handleBadRequest(
                new MissingServletRequestPartException("file"), req);
        assertThat(missingPart.getStatusCode().value()).isEqualTo(400);
        assertThat(missingPart.getBody().simulationErrorCode().getCode()).isEqualTo("SIM-400-001");
        assertThat(missingPart.getBody().details()).containsEntry("field", "file");

        ResponseEntity<SimulationErrorResponse> multipart = handler.handleBadRequest(
                new MultipartException("malformed multipart"), req);
        assertThat(multipart.getStatusCode().value()).isEqualTo(400);
        assertThat(multipart.getBody().simulationErrorCode().getCode()).isEqualTo("SIM-400-001");
        String json = com.sconnect.common.util.JacksonUtil.toString(tooLarge.getBody());
        assertThat(json)
                .contains("\"status\":400")
                .contains("\"message\":")
                .contains("\"errorCode\":30")
                .contains("\"timestamp\":")
                .contains("\"simulationErrorCode\":\"SIM-400-004\"")
                .contains("\"traceId\":\"trace-upload-001\"")
                .contains("\"details\":");
    }

    // --- PBI-10 diagram endpoint (AC-10-2 / AC-10-9) ---

    private static final UUID DIAGRAM_TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID DIAGRAM_USER_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID DIAGRAM_TASK_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final byte[] SLD_SVG_BYTES =
            "<svg xmlns=\"http://www.w3.org/2000/svg\"><text>Bus 1</text></svg>"
                    .getBytes(StandardCharsets.UTF_8);

    private static SecurityUser diagramUser() {
        SecurityUser user = new SecurityUser(new UserId(DIAGRAM_USER_ID));
        user.setTenantId(TenantId.fromUUID(DIAGRAM_TENANT_ID));
        return user;
    }

    private static MockMvc diagramMockMvc(SimulationOrchestrationService service) {
        return MockMvcBuilders.standaloneSetup(new SimulationController(service))
                .setControllerAdvice(new SimulationExceptionHandler())
                .build();
    }

    @Test
    void getTaskDiagramEndpointIsSvgReadEndpointWithOptionalTypeParam() throws Exception {
        Method diagram = SimulationController.class.getDeclaredMethod("getTaskDiagram", UUID.class, String.class);

        assertThat(diagram.getReturnType()).isEqualTo(ResponseEntity.class);
        GetMapping mapping = diagram.getAnnotation(GetMapping.class);
        assertThat(mapping).isNotNull();
        assertThat(mapping.value()).containsExactly("/tasks/{taskId}/diagram");
        PreAuthorize preAuthorize = diagram.getAnnotation(PreAuthorize.class);
        assertThat(preAuthorize).isNotNull();
        assertThat(preAuthorize.value())
                .contains("SIMULATION_ENGINEER", "TENANT_ADMIN", "SYS_ADMIN")
                .doesNotContain("CUSTOMER_USER");

        Parameter[] parameters = diagram.getParameters();
        assertThat(parameters[0].getAnnotation(PathVariable.class).value()).isEqualTo("taskId");
        RequestParam typeParam = parameters[1].getAnnotation(RequestParam.class);
        assertThat(typeParam).isNotNull();
        assertThat(typeParam.value()).isEqualTo("type");
        assertThat(typeParam.required()).isFalse();
    }

    @Test
    void getTaskDiagramReturns200WithFrozenSvgContentTypeAndDefaultType() throws Exception {
        SimulationOrchestrationService service = mock(SimulationOrchestrationService.class);
        SecurityUser user = diagramUser();
        when(service.getTaskDiagram(user, DIAGRAM_TASK_ID, null)).thenReturn(SLD_SVG_BYTES);
        when(service.getTaskDiagram(user, DIAGRAM_TASK_ID, "SLD")).thenReturn(SLD_SVG_BYTES);
        when(service.getTaskDiagram(user, DIAGRAM_TASK_ID, "NAD")).thenReturn(SLD_SVG_BYTES);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
        try {
            MockMvc mockMvc = diagramMockMvc(service);

            // type omitted -> SLD
            mockMvc.perform(get("/api/simulation/tasks/" + DIAGRAM_TASK_ID + "/diagram"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Content-Type", "image/svg+xml; charset=UTF-8"))
                    .andExpect(content().contentTypeCompatibleWith(
                            MediaType.parseMediaType("image/svg+xml;charset=UTF-8")))
                    .andExpect(content().bytes(SLD_SVG_BYTES));

            MvcResult sldResult = mockMvc.perform(get("/api/simulation/tasks/" + DIAGRAM_TASK_ID + "/diagram")
                            .param("type", "SLD"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Content-Type", "image/svg+xml; charset=UTF-8"))
                    .andReturn();
            assertThat(sldResult.getResponse().getContentAsByteArray()).isEqualTo(SLD_SVG_BYTES);
            assertThat(new String(sldResult.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8))
                    .startsWith("<svg");

            mockMvc.perform(get("/api/simulation/tasks/" + DIAGRAM_TASK_ID + "/diagram")
                            .param("type", "NAD"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Content-Type", "image/svg+xml; charset=UTF-8"))
                    .andExpect(content().bytes(SLD_SVG_BYTES));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void getTaskDiagramMapsServiceErrorsToFrozenEnvelopes() throws Exception {
        SimulationOrchestrationService service = mock(SimulationOrchestrationService.class);
        SecurityUser user = diagramUser();
        when(service.getTaskDiagram(user, DIAGRAM_TASK_ID, ""))
                .thenThrow(CoreSimulationException.badRequest("type is invalid", "type", "", "SLD or NAD"));
        when(service.getTaskDiagram(user, DIAGRAM_TASK_ID, "XYZ"))
                .thenThrow(CoreSimulationException.badRequest("type is invalid", "type", "XYZ", "SLD or NAD"));
        when(service.getTaskDiagram(user, DIAGRAM_TASK_ID, null))
                .thenThrow(CoreSimulationException.featureNotAvailable("diagramEnabled"));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
        try {
            MockMvc mockMvc = diagramMockMvc(service);

            MockHttpServletResponse invalidType = mockMvc.perform(get("/api/simulation/tasks/" + DIAGRAM_TASK_ID
                            + "/diagram").param("type", "XYZ"))
                    .andExpect(status().isBadRequest())
                    .andReturn().getResponse();
            assertThat(invalidType.getContentAsString())
                    .contains("\"simulationErrorCode\":\"SIM-400-001\"")
                    .contains("\"field\":\"type\"");

            MockHttpServletResponse emptyType = mockMvc.perform(get("/api/simulation/tasks/" + DIAGRAM_TASK_ID
                            + "/diagram").param("type", ""))
                    .andExpect(status().isBadRequest())
                    .andReturn().getResponse();
            assertThat(emptyType.getContentAsString()).contains("\"simulationErrorCode\":\"SIM-400-001\"");

            MockHttpServletResponse disabled = mockMvc.perform(get("/api/simulation/tasks/" + DIAGRAM_TASK_ID
                            + "/diagram"))
                    .andExpect(status().isNotImplemented())
                    .andReturn().getResponse();
            assertThat(disabled.getContentAsString()).contains("\"simulationErrorCode\":\"SIM-501-001\"");
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    // --- PBI-12 task search filters & manual cancel (AC-12-1 / AC-12-3..12-6) ---

    private static final UUID CANCEL_TASK_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");

    private static SimulationController mockMvcController(SimulationOrchestrationService service) {
        return new SimulationController(service);
    }

    @Test
    void listTasksEndpointExposesAllSevenQueryFilters() throws Exception {
        Method listTasks = SimulationController.class.getDeclaredMethod("listTasks",
                int.class, int.class, String.class, UUID.class, String.class, String.class, String.class);
        GetMapping mapping = listTasks.getAnnotation(GetMapping.class);
        assertThat(mapping).isNotNull();
        assertThat(mapping.value()).containsExactly("/tasks");
        PreAuthorize preAuthorize = listTasks.getAnnotation(PreAuthorize.class);
        assertThat(preAuthorize.value()).contains("SIMULATION_ENGINEER", "TENANT_ADMIN", "SYS_ADMIN")
                .doesNotContain("CUSTOMER_USER");

        Parameter[] parameters = listTasks.getParameters();
        assertThat(parameters).hasSize(7);
        assertThat(parameters[0].getAnnotation(RequestParam.class).value()).isEqualTo("page");
        assertThat(parameters[0].getAnnotation(RequestParam.class).defaultValue()).isEqualTo("0");
        assertThat(parameters[1].getAnnotation(RequestParam.class).value()).isEqualTo("size");
        assertThat(parameters[1].getAnnotation(RequestParam.class).defaultValue()).isEqualTo("20");
        assertThat(parameters[2].getAnnotation(RequestParam.class).value()).isEqualTo("status");
        assertThat(parameters[3].getAnnotation(RequestParam.class).value()).isEqualTo("modelId");
        assertThat(parameters[4].getAnnotation(RequestParam.class).value()).isEqualTo("taskType");
        assertThat(parameters[5].getAnnotation(RequestParam.class).value()).isEqualTo("createdFrom");
        assertThat(parameters[6].getAnnotation(RequestParam.class).value()).isEqualTo("createdTo");
        for (int i = 2; i < 7; i++) {
            assertThat(parameters[i].getAnnotation(RequestParam.class).required()).isFalse();
        }
    }

    @Test
    void listTasksForwardsFiltersToOrchestrationService() throws Exception {
        SimulationOrchestrationService service = mock(SimulationOrchestrationService.class);
        SecurityUser user = diagramUser();
        SimulationTaskPageResponse expected = new SimulationTaskPageResponse(List.of(), 0L, 0, 20);
        when(service.listTasks(DIAGRAM_TENANT_ID, 0, 20, "SUCCEEDED", null, "N1_SECURITY_ANALYSIS",
                "2026-12-01T00:00:00Z", "2026-12-31T23:59:59Z")).thenReturn(expected);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
        try {
            MockMvc mockMvc = diagramMockMvc(service);
            mockMvc.perform(get("/api/simulation/tasks")
                            .param("status", "SUCCEEDED")
                            .param("taskType", "N1_SECURITY_ANALYSIS")
                            .param("createdFrom", "2026-12-01T00:00:00Z")
                            .param("createdTo", "2026-12-31T23:59:59Z"))
                    .andExpect(status().isOk());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void listTasksMapsInvalidFilterTo400() throws Exception {
        SimulationOrchestrationService service = mock(SimulationOrchestrationService.class);
        SecurityUser user = diagramUser();
        when(service.listTasks(DIAGRAM_TENANT_ID, 0, 20, null, null, null, "not-a-date", null))
                .thenThrow(CoreSimulationException.badRequest("createdFrom is not a valid ISO-8601 UTC timestamp",
                        "createdFrom", "not-a-date", "ISO-8601 UTC timestamp"));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
        try {
            MockMvc mockMvc = diagramMockMvc(service);
            mockMvc.perform(get("/api/simulation/tasks").param("createdFrom", "not-a-date"))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().string(org.hamcrest.Matchers.containsString(
                            "\"simulationErrorCode\":\"SIM-400-001\"")));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void cancelTaskEndpointIsAcceptedPostWithEngineerTenantAdminSysAdminAccess() throws Exception {
        Method cancel = SimulationController.class.getDeclaredMethod("cancelTask", UUID.class);

        assertThat(cancel.getReturnType()).isEqualTo(SimulationTaskResponse.class);
        ResponseStatus responseStatus = cancel.getAnnotation(ResponseStatus.class);
        assertThat(responseStatus).isNotNull();
        assertThat(responseStatus.value()).isEqualTo(HttpStatus.ACCEPTED);
        PostMapping postMapping = cancel.getAnnotation(PostMapping.class);
        assertThat(postMapping).isNotNull();
        assertThat(postMapping.value()).containsExactly("/tasks/{taskId}/cancel");
        PreAuthorize preAuthorize = cancel.getAnnotation(PreAuthorize.class);
        assertThat(preAuthorize).isNotNull();
        assertThat(preAuthorize.value())
                .contains("SIMULATION_ENGINEER", "TENANT_ADMIN", "SYS_ADMIN")
                .doesNotContain("CUSTOMER_USER");
        assertThat(cancel.getParameters()[0].getAnnotation(PathVariable.class).value()).isEqualTo("taskId");
    }

    @Test
    void cancelTaskReturns202WithCancelledTaskBody() throws Exception {
        SimulationOrchestrationService service = mock(SimulationOrchestrationService.class);
        SecurityUser user = diagramUser();
        SimulationTaskResponse cancelled = new SimulationTaskResponse(CANCEL_TASK_ID.toString(),
                DIAGRAM_TENANT_ID.toString(), "Load flow run", SimulationTaskType.LOAD_FLOW,
                SimulationTaskStatus.CANCELLED, 100, null, null, null, null, null, DIAGRAM_USER_ID.toString(),
                "2026-12-23T00:00:00Z", null, "2026-12-23T00:00:10Z", null, null, null, null, "trace-cancel");
        when(service.cancelTask(user, CANCEL_TASK_ID)).thenReturn(cancelled);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
        try {
            MockMvc mockMvc = diagramMockMvc(service);
            mockMvc.perform(post("/api/simulation/tasks/" + CANCEL_TASK_ID + "/cancel"))
                    .andExpect(status().isAccepted())
                    .andExpect(content().string(org.hamcrest.Matchers.containsString(
                            "\"status\":\"CANCELLED\"")));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void cancelTaskDelegatesCurrentUserAndTaskIdToOrchestration() {
        SimulationOrchestrationService service = mock(SimulationOrchestrationService.class);
        SimulationController controller = mockMvcController(service);
        SecurityUser user = diagramUser();
        SimulationTaskResponse cancelled = new SimulationTaskResponse(CANCEL_TASK_ID.toString(),
                DIAGRAM_TENANT_ID.toString(), "Load flow run", SimulationTaskType.LOAD_FLOW,
                SimulationTaskStatus.CANCELLED, 100, null, null, null, null, null, DIAGRAM_USER_ID.toString(),
                "2026-12-23T00:00:00Z", null, "2026-12-23T00:00:10Z", null, null, null, null, "trace-cancel");
        when(service.cancelTask(user, CANCEL_TASK_ID)).thenReturn(cancelled);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
        try {
            assertThat(controller.cancelTask(CANCEL_TASK_ID)).isEqualTo(cancelled);
            org.mockito.Mockito.verify(service).cancelTask(user, CANCEL_TASK_ID);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
