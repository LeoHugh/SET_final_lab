// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.queue.util.ScCoreComponent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sconnect.common.util.JacksonUtil;
import com.sconnect.server.common.data.alarm.AlarmCreateOrUpdateActiveRequest;
import com.sconnect.server.common.data.alarm.AlarmSeverity;
import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.service.telemetry.AlarmSubscriptionService;
import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.model.CoreSimulationContracts.Violation;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationViolationEvent;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ViolationSeverity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Violation sink for SUCCEEDED simulation tasks.
 *
 * <p>When {@code simulation.alert-stub=true} (Sprint 1) every violation is emitted as one
 * single-line 16-field JSON log with {@code eventType=SIMULATION_VIOLATION}; the platform
 * {@code alarm} table is never touched.</p>
 *
 * <p>When {@code simulation.alert-stub=false} (PBI-11) every violation becomes a real platform
 * {@code Alarm} created through {@link AlarmSubscriptionService#createAlarm}. The alarm type is
 * {@code SIMULATION_VIOLATION:<taskId>:<violationId>} so re-consuming {@code sim.task.res} is
 * naturally idempotent, the originator is the tenant itself so device alarms are never disturbed,
 * and a missing alarm service or a non-fatal failure (e.g. tenant alarm templates disabled,
 * UC-07 AF3) only degrades to an audit log without touching task state.</p>
 */
@ScCoreComponent
@Service
public class SimulationViolationStubService {

    public static final String EVENT_TYPE = "SIMULATION_VIOLATION";
    public static final String ALARM_TYPE_PREFIX = "SIMULATION_VIOLATION:";

    private static final Logger VIOLATION_LOG = LoggerFactory.getLogger(EVENT_TYPE);
    private static final Logger AUDIT_LOG = LoggerFactory.getLogger("SIMULATION_ALERT_AUDIT");
    private static final Logger log = LoggerFactory.getLogger(SimulationViolationStubService.class);

    private final CoreSimulationProperties properties;
    private final List<SimulationViolationEvent> capturedEvents = new CopyOnWriteArrayList<>();
    private final Set<String> emittedKeys = ConcurrentHashMap.newKeySet();
    private AlarmSubscriptionService alarmSubscriptionService;

    public SimulationViolationStubService(CoreSimulationProperties properties) {
        this.properties = properties;
    }

    @Autowired(required = false)
    public void setAlarmSubscriptionService(AlarmSubscriptionService alarmSubscriptionService) {
        this.alarmSubscriptionService = alarmSubscriptionService;
    }

    /**
     * Parses the shared-storage {@code result.json} payload and emits one event/alarm per violation.
     */
    public List<SimulationViolationEvent> recordViolations(String tenantId, String taskId, String modelId,
                                                           String resultJson) {
        if (resultJson == null || resultJson.isBlank()) {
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
        if (violations == null || violations.isEmpty()) {
            return List.of();
        }
        boolean alertStub = properties.isAlertStub();
        List<SimulationViolationEvent> emitted = new ArrayList<>();
        for (Violation violation : violations) {
            if (violation == null) {
                continue;
            }
            if (alertStub) {
                SimulationViolationEvent event = emit(tenantId, taskId, modelId, violation);
                if (event != null) {
                    emitted.add(event);
                }
            } else {
                createPlatformAlarm(tenantId, taskId, modelId, violation);
            }
        }
        return emitted;
    }

    private SimulationViolationEvent emit(String tenantId, String taskId, String modelId, Violation violation) {
        String violationKey = violationKey(violation);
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

    // --- PBI-11: real platform Alarm linkage ---

    private void createPlatformAlarm(String tenantId, String taskId, String modelId, Violation violation) {
        String violationKey = violationKey(violation);
        String dedupeKey = taskId + "|" + violationKey;
        String alarmType = ALARM_TYPE_PREFIX + taskId + ":" + violationKey;
        String summary = describe(violation);
        if (!emittedKeys.add(dedupeKey)) {
            return;
        }
        if (alarmSubscriptionService == null) {
            log.warn("Simulation violation summary (alarm service unavailable) task={} violation={} {}",
                    taskId, violationKey, summary);
            auditAlarm("SIMULATION_ALARM_SKIPPED", tenantId, taskId, violationKey, violation.severity(),
                    alarmType, "ALARM_SERVICE_UNAVAILABLE");
            return;
        }
        TenantId tenant;
        try {
            tenant = TenantId.fromUUID(UUID.fromString(tenantId));
        } catch (RuntimeException e) {
            log.warn("Simulation violation summary (invalid tenantId '{}') task={} violation={} {}",
                    tenantId, taskId, violationKey, summary);
            auditAlarm("SIMULATION_ALARM_SKIPPED", tenantId, taskId, violationKey, violation.severity(),
                    alarmType, "INVALID_TENANT");
            return;
        }
        long now = System.currentTimeMillis();
        try {
            JsonNode details = buildAlarmDetails(tenantId, taskId, modelId, violationKey, violation, summary);
            AlarmCreateOrUpdateActiveRequest request = AlarmCreateOrUpdateActiveRequest.builder()
                    .tenantId(tenant)
                    .originator(tenant)
                    .type(alarmType)
                    .severity(toAlarmSeverity(violation.severity()))
                    .startTs(now)
                    .endTs(now)
                    .details(details)
                    .build();
            alarmSubscriptionService.createAlarm(request);
            auditAlarm("SIMULATION_ALARM_CREATED", tenantId, taskId, violationKey, violation.severity(),
                    alarmType, null);
        } catch (RuntimeException e) {
            // UC-07 AF3 / AC-11-5: a non-fatal alarm failure must never change the SUCCEEDED task.
            log.warn("Simulation platform alarm skipped for task {} violation {}: {}", taskId, violationKey,
                    e.getMessage());
            log.warn("Simulation violation summary task={} violation={} {}", taskId, violationKey, summary);
            auditAlarm("SIMULATION_ALARM_SKIPPED", tenantId, taskId, violationKey, violation.severity(),
                    alarmType, e.getClass().getSimpleName());
        }
    }

    private JsonNode buildAlarmDetails(String tenantId, String taskId, String modelId, String violationKey,
                                       Violation violation, String message) {
        ObjectNode details = JsonNodeFactory.instance.objectNode();
        details.put("source", "SIMULATION");
        details.put("tenantId", tenantId);
        details.put("taskId", taskId);
        details.put("modelId", modelId);
        details.put("violationId", violationKey);
        details.put("phase", violation.phase());
        details.put("contingencyId", violation.contingencyId());
        details.put("elementId", violation.elementId());
        details.put("violationType", violation.type() == null ? null : violation.type().name());
        details.put("value", violation.value());
        details.put("limit", violation.limit());
        details.put("unit", violation.unit());
        details.put("message", message);
        return details;
    }

    private static AlarmSeverity toAlarmSeverity(ViolationSeverity severity) {
        if (severity == null) {
            return AlarmSeverity.INDETERMINATE;
        }
        return switch (severity) {
            case CRITICAL -> AlarmSeverity.CRITICAL;
            case MAJOR -> AlarmSeverity.MAJOR;
            case MINOR -> AlarmSeverity.MINOR;
            case WARNING -> AlarmSeverity.WARNING;
            case INDETERMINATE -> AlarmSeverity.INDETERMINATE;
        };
    }

    private static void auditAlarm(String event, String tenantId, String taskId, String violationId,
                                   ViolationSeverity severity, String alarmType, String reason) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("event", event);
        entry.put("tenantId", tenantId == null ? "" : tenantId);
        entry.put("taskId", taskId == null ? "" : taskId);
        entry.put("violationId", violationId == null ? "" : violationId);
        entry.put("severity", severity == null ? "INDETERMINATE" : severity.name());
        entry.put("alarmType", alarmType == null ? "" : alarmType);
        if (reason != null) {
            entry.put("reason", reason);
        }
        AUDIT_LOG.info(JacksonUtil.writeValueAsString(entry));
    }

    private static String violationKey(Violation violation) {
        return violation.violationId() != null && !violation.violationId().isBlank()
                ? violation.violationId()
                : violation.type() + ":" + violation.phase() + ":" + violation.contingencyId()
                + ":" + violation.elementId();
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
