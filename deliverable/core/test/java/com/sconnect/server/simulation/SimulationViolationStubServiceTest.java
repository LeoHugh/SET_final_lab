// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation;

import com.fasterxml.jackson.databind.JsonNode;
import com.sconnect.common.util.JacksonUtil;
import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationViolationEvent;
import com.sconnect.server.simulation.model.CoreSimulationContracts.Violation;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ViolationSeverity;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ViolationType;
import com.sconnect.server.simulation.service.SimulationViolationStubService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sprint 1 alert stub contract: one 16-field {@code SIMULATION_VIOLATION} log event per violation,
 * idempotent per {@code (taskId, violationId)}, zero events for a clean result and zero events when
 * {@code SC_SIM_ALERT_STUB=false}.
 */
class SimulationViolationStubServiceTest {

    private static final String TENANT_ID = "11111111-1111-1111-1111-111111111111";
    private static final String TASK_ID = "22222222-2222-2222-2222-222222222222";
    private static final String MODEL_ID = "33333333-3333-3333-3333-333333333333";

    private CoreSimulationProperties properties;
    private SimulationViolationStubService service;

    @BeforeEach
    void setUp() {
        properties = new CoreSimulationProperties();
        service = new SimulationViolationStubService(properties);
    }

    private static Violation underVoltage(String violationId, String elementId, String elementName) {
        return new Violation(violationId, "LOAD_FLOW", null, ViolationType.BUS_UNDER_VOLTAGE,
                elementId, elementName, 0.91, 0.95, "pu", ViolationSeverity.MAJOR);
    }

    private static Violation branchOverload(String violationId) {
        return new Violation(violationId, "LOAD_FLOW", null, ViolationType.BRANCH_OVERLOAD,
                "LINE-1", "Line 1", 118.0, 100.0, "%", ViolationSeverity.CRITICAL);
    }

    @Test
    void alertStubEmitsOneSixteenFieldEventPerViolation() {
        List<Violation> violations = List.of(underVoltage("V-1", "BUS-1", "Bus 1"), branchOverload("V-2"));

        List<SimulationViolationEvent> emitted =
                service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID, violations);

        assertThat(emitted).hasSize(2);
        assertThat(SimulationViolationEvent.class.getRecordComponents()).hasSize(16);

        SimulationViolationEvent first = emitted.get(0);
        assertThat(first.eventId()).isNotBlank();
        assertThat(UUID.fromString(first.eventId())).isNotNull();
        assertThat(first.eventType()).isEqualTo("SIMULATION_VIOLATION");
        assertThat(first.tenantId()).isEqualTo(TENANT_ID);
        assertThat(first.taskId()).isEqualTo(TASK_ID);
        assertThat(first.modelId()).isEqualTo(MODEL_ID);
        assertThat(Instant.parse(first.occurredAt())).isNotNull();
        assertThat(first.severity()).isEqualTo(ViolationSeverity.MAJOR);
        assertThat(first.violationType()).isEqualTo(ViolationType.BUS_UNDER_VOLTAGE);
        assertThat(first.phase()).isEqualTo("LOAD_FLOW");
        assertThat(first.contingencyId()).isNull();
        assertThat(first.elementId()).isEqualTo("BUS-1");
        assertThat(first.elementName()).isEqualTo("Bus 1");
        assertThat(first.value()).isEqualTo(0.91);
        assertThat(first.limit()).isEqualTo(0.95);
        assertThat(first.unit()).isEqualTo("pu");
        assertThat(first.message()).isEqualTo("BUS_UNDER_VOLTAGE on Bus 1 value=0.91pu limit=0.95pu");

        SimulationViolationEvent second = emitted.get(1);
        assertThat(second.eventId()).isNotEqualTo(first.eventId());
        assertThat(second.violationType()).isEqualTo(ViolationType.BRANCH_OVERLOAD);
        assertThat(second.severity()).isEqualTo(ViolationSeverity.CRITICAL);
        assertThat(second.message()).isEqualTo("BRANCH_OVERLOAD on Line 1 value=118.0% limit=100.0%");

        // Serialized event carries exactly the 16 frozen fields (nulls included).
        JsonNode serialized = JacksonUtil.toJsonNode(JacksonUtil.writeValueAsString(first));
        assertThat(serialized.size()).isEqualTo(16);
        List<String> fieldNames = new ArrayList<>();
        serialized.fieldNames().forEachRemaining(fieldNames::add);
        assertThat(fieldNames).containsExactlyInAnyOrder("eventId", "eventType", "tenantId", "taskId",
                "modelId", "occurredAt", "severity", "violationType", "phase", "contingencyId",
                "elementId", "elementName", "value", "limit", "unit", "message");
        assertThat(serialized.get("eventType").asText()).isEqualTo("SIMULATION_VIOLATION");
        assertThat(serialized.get("contingencyId").isNull()).isTrue();

        assertThat(service.getCapturedEvents()).hasSize(2);
        assertThat(service.isEnabled()).isTrue();
    }

    @Test
    void resultJsonPayloadEmitsOneEventPerViolation() {
        String resultJson = "{\"schemaVersion\":\"1.0\",\"taskId\":\"" + TASK_ID + "\",\"violations\":["
                + "{\"violationId\":\"V-1\",\"phase\":\"N1\",\"contingencyId\":\"C-1\","
                + "\"type\":\"BUS_OVER_VOLTAGE\",\"elementId\":\"BUS-2\",\"elementName\":\"Bus 2\","
                + "\"value\":1.08,\"limit\":1.05,\"unit\":\"pu\",\"severity\":\"MINOR\"},"
                + "{\"violationId\":\"V-2\",\"phase\":\"LOAD_FLOW\",\"contingencyId\":null,"
                + "\"type\":\"BRANCH_OVERLOAD\",\"elementId\":\"LINE-9\",\"elementName\":null,"
                + "\"value\":120.0,\"limit\":100.0,\"unit\":\"%\",\"severity\":\"CRITICAL\"},"
                + "{\"phase\":\"LOAD_FLOW\",\"type\":\"BUS_UNDER_VOLTAGE\",\"elementId\":\"BUS-3\","
                + "\"elementName\":\"\",\"value\":0.9,\"limit\":0.95,\"unit\":\"pu\",\"severity\":\"WARNING\"}"
                + "]}";

        List<SimulationViolationEvent> emitted =
                service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID, resultJson);

        assertThat(emitted).hasSize(3);

        SimulationViolationEvent n1 = emitted.get(0);
        assertThat(n1.violationType()).isEqualTo(ViolationType.BUS_OVER_VOLTAGE);
        assertThat(n1.severity()).isEqualTo(ViolationSeverity.MINOR);
        assertThat(n1.phase()).isEqualTo("N1");
        assertThat(n1.contingencyId()).isEqualTo("C-1");
        assertThat(n1.message()).isEqualTo(
                "BUS_OVER_VOLTAGE on Bus 2 value=1.08pu limit=1.05pu contingency=C-1");

        SimulationViolationEvent noElementName = emitted.get(1);
        assertThat(noElementName.elementName()).isNull();
        assertThat(noElementName.message()).isEqualTo("BRANCH_OVERLOAD on LINE-9 value=120.0% limit=100.0%");

        SimulationViolationEvent noViolationId = emitted.get(2);
        assertThat(noViolationId.violationType()).isEqualTo(ViolationType.BUS_UNDER_VOLTAGE);
        assertThat(noViolationId.severity()).isEqualTo(ViolationSeverity.WARNING);
        assertThat(noViolationId.message()).isEqualTo("BUS_UNDER_VOLTAGE on BUS-3 value=0.9pu limit=0.95pu");
        assertThat(UUID.fromString(noViolationId.eventId())).isNotNull();

        assertThat(service.getCapturedEvents()).hasSize(3);
    }

    @Test
    void emissionIsIdempotentPerTaskAndViolationId() {
        Violation violation = underVoltage("V-1", "BUS-1", "Bus 1");

        assertThat(service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID, List.of(violation))).hasSize(1);
        assertThat(service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID, List.of(violation))).isEmpty();
        assertThat(service.getCapturedEvents()).hasSize(1);

        // Same violationId under another taskId is a distinct (taskId, violationId) pair.
        String otherTaskId = UUID.randomUUID().toString();
        assertThat(service.recordViolations(TENANT_ID, otherTaskId, MODEL_ID, List.of(violation))).hasSize(1);
        assertThat(service.getCapturedEvents()).hasSize(2);

        // Violations without a violationId fall back to a composite key that is also idempotent.
        Violation withoutId = underVoltage(null, "BUS-2", "Bus 2");
        assertThat(service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID, List.of(withoutId))).hasSize(1);
        assertThat(service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID, List.of(withoutId))).isEmpty();
        assertThat(service.getCapturedEvents()).hasSize(3);
    }

    @Test
    void clearCapturedEventsResetsIdempotencyState() {
        Violation violation = underVoltage("V-1", "BUS-1", "Bus 1");
        assertThat(service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID, List.of(violation))).hasSize(1);

        service.clearCapturedEvents();

        assertThat(service.getCapturedEvents()).isEmpty();
        assertThat(service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID, List.of(violation))).hasSize(1);
        assertThat(service.getCapturedEvents()).hasSize(1);
    }

    @Test
    void cleanResultEmitsZeroEvents() {
        assertThat(service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID, List.of())).isEmpty();
        assertThat(service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID, (List<Violation>) null)).isEmpty();
        assertThat(service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID, "{\"violations\":[]}")).isEmpty();
        assertThat(service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID,
                "{\"taskId\":\"" + TASK_ID + "\",\"violations\":[]}")).isEmpty();
        assertThat(service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID, "{\"taskId\":\"x\"}")).isEmpty();
        assertThat(service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID, (String) null)).isEmpty();
        assertThat(service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID, "   ")).isEmpty();

        assertThat(service.getCapturedEvents()).isEmpty();
    }

    @Test
    void alertStubDisabledEmitsNothing() {
        properties.setAlertStub(false);
        assertThat(service.isEnabled()).isFalse();

        assertThat(service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID,
                List.of(underVoltage("V-1", "BUS-1", "Bus 1")))).isEmpty();
        assertThat(service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID,
                "{\"violations\":[{\"violationId\":\"V-1\",\"type\":\"BUS_OVER_VOLTAGE\",\"phase\":\"LOAD_FLOW\","
                        + "\"elementId\":\"BUS-1\",\"value\":1.1,\"limit\":1.05,\"unit\":\"pu\",\"severity\":\"MAJOR\"}]}"))
                .isEmpty();

        assertThat(service.getCapturedEvents()).isEmpty();
    }

    @Test
    void malformedPayloadsAreSafelyIgnored() {
        assertThat(service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID, "{not-json")).isEmpty();
        assertThat(service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID,
                "{\"violations\":{\"violationId\":\"V-1\"}}")).isEmpty();

        List<SimulationViolationEvent> emitted = service.recordViolations(TENANT_ID, TASK_ID, MODEL_ID,
                "{\"violations\":[null,{\"violationId\":\"V-9\",\"phase\":\"LOAD_FLOW\","
                        + "\"type\":\"BUS_UNDER_VOLTAGE\",\"elementId\":\"BUS-9\",\"value\":0.9,"
                        + "\"limit\":0.95,\"unit\":\"pu\",\"severity\":\"MINOR\"}]}");

        assertThat(emitted).hasSize(1);
        assertThat(emitted.get(0).message())
                .isEqualTo("BUS_UNDER_VOLTAGE on BUS-9 value=0.9pu limit=0.95pu");
        assertThat(service.getCapturedEvents()).hasSize(1);
    }
}
