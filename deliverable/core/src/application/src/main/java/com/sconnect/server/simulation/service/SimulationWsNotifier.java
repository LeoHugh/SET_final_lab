// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.queue.util.ScCoreComponent;
import com.sconnect.common.util.JacksonUtil;
import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.controller.plugin.ScWebSocketHandler;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskStatus;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskStatusEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Pushes 8-field {@code SIMULATION_TASK_STATUS} events to every WebSocket session of a tenant.
 * Transport failures are swallowed so task state handling is never rolled back by a push error.
 *
 * <p>Sprint 4 (4.4.5) s4-events: in cluster mode ({@code SC_SIM_CLUSTER_ENABLED}) the event is
 * published exactly once to the shared Redis pub/sub bus ({@link SimulationWsEventBus}); the
 * originating core delivers it locally and every other core delivers it only to its own local
 * connections (origin node id is filtered on receipt, so a status transition is never published
 * or delivered twice). Single-node mode (no bus) behaves exactly as before.</p>
 */
@ScCoreComponent
@Service
public class SimulationWsNotifier {

    public static final String EVENT_TYPE = "SIMULATION_TASK_STATUS";

    private static final Logger log = LoggerFactory.getLogger(SimulationWsNotifier.class);

    private final ScWebSocketHandler webSocketHandler;
    private final SimulationWsEventBus eventBus;

    @Autowired
    public SimulationWsNotifier(ScWebSocketHandler webSocketHandler,
                               ObjectProvider<SimulationWsEventBus> eventBusProvider) {
        this(webSocketHandler, eventBusProvider == null ? null : eventBusProvider.getIfAvailable());
    }

    public SimulationWsNotifier(ScWebSocketHandler webSocketHandler) {
        this(webSocketHandler, (SimulationWsEventBus) null);
    }

    public SimulationWsNotifier(ScWebSocketHandler webSocketHandler, SimulationWsEventBus eventBus) {
        this.webSocketHandler = webSocketHandler;
        this.eventBus = eventBus;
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
        if (eventBus != null) {
            eventBus.publish(tenantId, json);
        }
    }
}
