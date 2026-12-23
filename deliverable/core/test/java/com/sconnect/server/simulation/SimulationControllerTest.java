// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation;

import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorCode;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorResponse;
import com.sconnect.server.simulation.model.CoreSimulationException;
import com.sconnect.server.simulation.web.SimulationController;
import com.sconnect.server.simulation.web.SimulationExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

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
}
