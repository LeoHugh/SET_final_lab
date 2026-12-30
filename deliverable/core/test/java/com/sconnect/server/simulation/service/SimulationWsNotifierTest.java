// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.controller.plugin.ScWebSocketHandler;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskStatus;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class SimulationWsNotifierTest {

    private static final String TENANT = "11111111-1111-4111-8111-111111111111";

    @Test
    void statusIsDeliveredLocallyOnceAndPublishedOnceToSharedBus() {
        ScWebSocketHandler handler = mock(ScWebSocketHandler.class);
        SimulationWsEventBus bus = mock(SimulationWsEventBus.class);
        SimulationWsNotifier notifier = new SimulationWsNotifier(handler, bus);

        notifier.notifyStatus(TENANT, "task-1", SimulationTaskStatus.RUNNING, 10,
                "2026-12-30T00:00:01Z", null, "trace-1");

        verify(handler).sendToTenant(any(TenantId.class), contains("\"taskId\":\"task-1\""));
        verify(bus).publish(eq(TENANT), contains("\"taskId\":\"task-1\""));
    }

    @Test
    void singleNodeModeDeliversOnlyLocallyWithoutBus() {
        ScWebSocketHandler handler = mock(ScWebSocketHandler.class);
        SimulationWsNotifier notifier = new SimulationWsNotifier(handler);

        notifier.notifyStatus(TENANT, "task-2", SimulationTaskStatus.SUCCEEDED, 100,
                "2026-12-30T00:00:02Z", null, "trace-2");

        verify(handler).sendToTenant(any(TenantId.class), contains("\"taskId\":\"task-2\""));
    }

    @Test
    void blankTenantIsIgnored() {
        ScWebSocketHandler handler = mock(ScWebSocketHandler.class);
        SimulationWsEventBus bus = mock(SimulationWsEventBus.class);
        SimulationWsNotifier notifier = new SimulationWsNotifier(handler, bus);

        notifier.sendEvent(" ", null);

        verifyNoInteractions(handler);
        verifyNoInteractions(bus);
    }
}
