// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.sconnect.common.util.JacksonUtil;
import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.model.CoreSimulationContracts.Violation;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationViolationEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Sprint 1 alert stub: when {@code simulation.alert-stub=true}, every violation of a SUCCEEDED
 * task is emitted as one single-line 16-field JSON log with {@code eventType=SIMULATION_VIOLATION}.
 * Emission is idempotent per {@code (taskId, violationId)}, a clean result emits zero events and the
 * platform {@code alarm} table is never touched.
 */
@Service
public class SimulationViolationStubService {

    public static final String EVENT_TYPE = "SIMULATION_VIOLATION";

    private static final Logger VIOLATION_LOG = LoggerFactory.getLogger(EVENT_TYPE);
    private static final Logger log = LoggerFactory.getLogger(SimulationViolationStubService.class);

    private final CoreSimulationProperties properties;
    private final List<SimulationViolationEvent> capturedEvents = new CopyOnWriteArrayList<>();
    private final Set<String> emittedKeys = ConcurrentHashMap.newKeySet();

    public SimulationViolationStubService(CoreSimulationProperties properties) {
        this.properties = properties;
    }

    /**
     * Parses the shared-storage {@code result.json} payload and emits one event per violation.
     */
    public List<SimulationViolationEvent> recordViolations(String tenantId, String taskId, String modelId,
                                                           String resultJson) {
        if (!properties.isAlertStub() || resultJson == null || resultJson.isBlank()) {
            return List.of();
        }
        JsonNode violationsNode;
        try {
            violationsNode = JacksonUtil.toJsonNode(resultJson).path("violations");
        } catch (RuntimeException e) {
            log.warn("Unable to parse violations for task {}: {}", taskId, e.getMessage());
            return List.of();
        }
        if (!violationsNode.isArray() || violationsNode.isEmpty()) {
            return List.of();
        }
        List<Violation> violations = new ArrayList<>();
        for (JsonNode node : violationsNode) {
            try {
                violations.add(JacksonUtil.treeToValueIgnoringUnknown(node, Violation.class));
            } catch (RuntimeException e) {
                log.warn("Skipping malformed violation for task {}: {}", taskId, e.getMessage());
            }
        }
        return recordViolations(tenantId, taskId, modelId, violations);
    }

    public List<SimulationViolationEvent> recordViolations(String tenantId, String taskId, String modelId,
                                                           List<Violation> violations) {
        if (!properties.isAlertStub() || violations == null || violations.isEmpty()) {
            return List.of();
        }
        List<SimulationViolationEvent> emitted = new ArrayList<>();
        for (Violation violation : violations) {
            if (violation == null) {
                continue;
            }
            SimulationViolationEvent event = emit(tenantId, taskId, modelId, violation);
            if (event != null) {
                emitted.add(event);
            }
        }
        return emitted;
    }

    private SimulationViolationEvent emit(String tenantId, String taskId, String modelId, Violation violation) {
        String violationKey = violation.violationId() != null && !violation.violationId().isBlank()
                ? violation.violationId()
                : violation.type() + ":" + violation.phase() + ":" + violation.contingencyId() + ":" + violation.elementId();
        String dedupeKey = taskId + "|" + violationKey;
        if (!emittedKeys.add(dedupeKey)) {
            return null;
        }
        SimulationViolationEvent event = new SimulationViolationEvent(
                UUID.randomUUID().toString(),
                EVENT_TYPE,
                tenantId,
                taskId,
                modelId,
                Instant.now().toString(),
                violation.severity(),
                violation.type(),
                violation.phase(),
                violation.contingencyId(),
                violation.elementId(),
                violation.elementName(),
                violation.value(),
                violation.limit(),
                violation.unit(),
                describe(violation));
        capturedEvents.add(event);
        VIOLATION_LOG.info(JacksonUtil.writeValueAsString(event));
        return event;
    }

    private static String describe(Violation violation) {
        String element = violation.elementName() != null && !violation.elementName().isBlank()
                ? violation.elementName() : violation.elementId();
        return violation.type() + " on " + element + " value=" + violation.value() + violation.unit()
                + " limit=" + violation.limit() + violation.unit()
                + (violation.contingencyId() == null ? "" : " contingency=" + violation.contingencyId());
    }

    public List<SimulationViolationEvent> getCapturedEvents() {
        return List.copyOf(capturedEvents);
    }

    public void clearCapturedEvents() {
        capturedEvents.clear();
        emittedKeys.clear();
    }

    public boolean isEnabled() {
        return properties.isAlertStub();
    }
}
