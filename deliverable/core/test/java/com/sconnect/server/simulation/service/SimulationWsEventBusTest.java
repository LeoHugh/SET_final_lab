// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.controller.plugin.ScWebSocketHandler;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SimulationWsEventBusTest {

    private static final String TENANT_A = "11111111-1111-4111-8111-111111111111";
    private static final String TENANT_B = "22222222-2222-4222-8222-222222222222";

    private final ObjectMapper mapper = new ObjectMapper();
    private final ScWebSocketHandler handler = mock(ScWebSocketHandler.class);

    private static String eventJson(String tenant, String taskId) {
        return "{\"eventType\":\"SIMULATION_TASK_STATUS\",\"taskId\":\"" + taskId
                + "\",\"tenantId\":\"" + tenant + "\",\"status\":\"RUNNING\",\"progressPercent\":10}";
    }

    private static String envelope(String nodeId, String tenantId, String eventTenant, String taskId) {
        return "{\"nodeId\":\"" + nodeId + "\",\"tenantId\":\"" + tenantId + "\",\"event\":"
                + eventJson(eventTenant, taskId) + "}";
    }

    @Test
    void publishWritesSingleEnvelopeWithOriginNodeAndTenant() throws Exception {
        SimulationSharedRedisClient redis = mock(SimulationSharedRedisClient.class);
        when(redis.isEnabled()).thenReturn(true);
        SimulationWsEventBus bus = new SimulationWsEventBus(handler, redis, false);

        bus.publish(TENANT_A, eventJson(TENANT_A, "task-1"));

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(redis).publish(eq(SimulationWsEventBus.CHANNEL), payload.capture());
        JsonNode node = mapper.readTree(payload.getValue());
        assertThat(node.path("nodeId").asText()).isEqualTo(bus.nodeId());
        assertThat(node.path("tenantId").asText()).isEqualTo(TENANT_A);
        assertThat(node.path("event").path("taskId").asText()).isEqualTo("task-1");
        assertThat(bus.isSharedEnabled()).isTrue();
    }

    @Test
    void publishIsNoOpWithoutSharedRedis() {
        SimulationWsEventBus bus = new SimulationWsEventBus(handler, null, false);
        assertThat(bus.isSharedEnabled()).isFalse();
        bus.publish(TENANT_A, eventJson(TENANT_A, "task-1"));
        verifyNoInteractions(handler);
    }

    @Test
    void ownEventIsNotDeliveredTwiceOnOriginNode() {
        SimulationSharedRedisClient redis = mock(SimulationSharedRedisClient.class);
        when(redis.isEnabled()).thenReturn(true);
        SimulationWsEventBus bus = new SimulationWsEventBus(handler, redis, false);

        bus.deliverRemote(envelope(bus.nodeId(), TENANT_A, TENANT_A, "task-1"));

        verifyNoInteractions(handler);
    }

    @Test
    void remoteEventIsDeliveredOnlyToMatchingTenant() {
        SimulationSharedRedisClient redis = mock(SimulationSharedRedisClient.class);
        when(redis.isEnabled()).thenReturn(true);
        SimulationWsEventBus bus = new SimulationWsEventBus(handler, redis, false);

        bus.deliverRemote(envelope("other-node", TENANT_A, TENANT_A, "task-1"));

        ArgumentCaptor<TenantId> tenant = ArgumentCaptor.forClass(TenantId.class);
        verify(handler).sendToTenant(tenant.capture(), contains("task-1"));
        assertThat(tenant.getValue().getId()).isEqualTo(UUID.fromString(TENANT_A));
    }

    @Test
    void mismatchedTenantEnvelopeIsDropped() {
        SimulationSharedRedisClient redis = mock(SimulationSharedRedisClient.class);
        when(redis.isEnabled()).thenReturn(true);
        SimulationWsEventBus bus = new SimulationWsEventBus(handler, redis, false);

        bus.deliverRemote(envelope("other-node", TENANT_A, TENANT_B, "task-1"));

        verify(handler, never()).sendToTenant(any(), anyString());
    }

    @Test
    void malformedOrTenantlessMessagesAreDroppedWithoutThrowing() {
        SimulationSharedRedisClient redis = mock(SimulationSharedRedisClient.class);
        when(redis.isEnabled()).thenReturn(true);
        SimulationWsEventBus bus = new SimulationWsEventBus(handler, redis, false);

        bus.deliverRemote("{not-json");
        bus.deliverRemote(null);
        bus.deliverRemote("{\"nodeId\":\"other-node\",\"tenantId\":\"not-a-uuid\",\"event\":"
                + eventJson("not-a-uuid", "task-1") + "}");
        bus.deliverRemote("{\"nodeId\":\"other-node\"}");

        verifyNoInteractions(handler);
    }
}
