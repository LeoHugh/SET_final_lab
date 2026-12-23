// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.common.util.JacksonUtil;
import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.controller.plugin.ScWebSocketHandler;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskStatus;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskStatusEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Pushes 8-field {@code SIMULATION_TASK_STATUS} events to every WebSocket session of a tenant.
 * Transport failures are swallowed so task state handling is never rolled back by a push error.
 */
@Service
public class SimulationWsNotifier {

    public static final String EVENT_TYPE = "SIMULATION_TASK_STATUS";

    private static final Logger log = LoggerFactory.getLogger(SimulationWsNotifier.class);

    private final ScWebSocketHandler webSocketHandler;

    public SimulationWsNotifier(ScWebSocketHandler webSocketHandler) {
        this.webSocketHandler = webSocketHandler;
    }

    public void notifyStatus(String tenantId, String taskId, SimulationTaskStatus status, int progressPercent,
                             String updatedAt, String errorCode, String traceId) {
        try {
            SimulationTaskStatusEvent event = new SimulationTaskStatusEvent(EVENT_TYPE, taskId, tenantId,
                    status, progressPercent, updatedAt, errorCode, traceId);
            sendEvent(tenantId, event);
        } catch (RuntimeException e) {
            log.warn("Failed to push simulation task status for task {}: {}", taskId, e.getMessage());
        }
    }

    public void sendEvent(String tenantId, SimulationTaskStatusEvent event) {
        if (tenantId == null || tenantId.isBlank() || event == null) {
            return;
        }
        TenantId tenant = TenantId.fromUUID(UUID.fromString(tenantId));
        String json = JacksonUtil.writeValueAsString(event);
        webSocketHandler.sendToTenant(tenant, json);
    }
}
