// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.queue.util.ScCoreComponent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.controller.plugin.ScWebSocketHandler;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPubSub;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Sprint 4 (4.4.5) s4-events: cross-core WebSocket event bus for simulation task status events.
 *
 * <p>In cluster mode ({@code SC_SIM_CLUSTER_ENABLED}, reusing the shared Redis client) core
 * publishes <em>one</em> envelope per status transition on the Redis pub/sub channel
 * {@link #CHANNEL}. The originating node delivers to its own local WebSocket sessions directly
 * (see {@link SimulationWsNotifier}) and every other node delivers the message only to its own
 * local connections. Envelopes carry the originating {@code nodeId} (self messages are ignored on
 * receipt, so a transition is never delivered twice) and the {@code tenantId}, which must match
 * the event tenant (tenant isolation). Single-node mode (cluster disabled) never opens a
 * subscriber thread, keeping the existing local-only behaviour unchanged.</p>
 */
@ScCoreComponent
@Service
public class SimulationWsEventBus {

    public static final String CHANNEL = "sc:sim:ws:task-status";

    private static final Logger log = LoggerFactory.getLogger(SimulationWsEventBus.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final long RECONNECT_DELAY_MS = 1000L;

    private final ScWebSocketHandler webSocketHandler;
    private final SimulationSharedRedisClient redis;
    private final String nodeId = UUID.randomUUID().toString();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile JedisPubSub subscription;
    private volatile Jedis subscriberConnection;
    private volatile Thread subscriberThread;

    @Autowired
    public SimulationWsEventBus(ScWebSocketHandler webSocketHandler) {
        this(webSocketHandler, createClusterClient(), true);
    }

    SimulationWsEventBus(ScWebSocketHandler webSocketHandler, SimulationSharedRedisClient redis) {
        this(webSocketHandler, redis, true);
    }

    SimulationWsEventBus(ScWebSocketHandler webSocketHandler, SimulationSharedRedisClient redis, boolean startSubscriber) {
        this.webSocketHandler = webSocketHandler;
        this.redis = redis;
        if (startSubscriber && isSharedEnabled()) {
            startSubscriber();
        }
    }

    private static SimulationSharedRedisClient createClusterClient() {
        if (!SimulationSharedRedisClient.isClusterEnabled(System.getenv())) {
            return null;
        }
        return new SimulationSharedRedisClient();
    }

    public String nodeId() {
        return nodeId;
    }

    public boolean isSharedEnabled() {
        return redis != null && redis.isEnabled();
    }

    /**
     * Publishes one status event to the shared bus for the other core nodes (best effort).
     */
    public void publish(String tenantId, String eventJson) {
        if (!isSharedEnabled() || tenantId == null || tenantId.isBlank()
                || eventJson == null || eventJson.isBlank()) {
            return;
        }
        try {
            ObjectNode envelope = MAPPER.createObjectNode();
            envelope.put("nodeId", nodeId);
            envelope.put("tenantId", tenantId);
            envelope.set("event", MAPPER.readTree(eventJson));
            redis.publish(CHANNEL, MAPPER.writeValueAsString(envelope));
        } catch (Exception e) {
            log.warn("Failed to publish simulation task status event to shared bus: {}", e.getMessage());
        }
    }

    /**
     * Handles one inbound bus message: ignores own events, enforces tenant isolation and delivers
     * the event to this node's local WebSocket sessions of that tenant only.
     */
    void deliverRemote(String payload) {
        if (payload == null || payload.isBlank()) {
            return;
        }
        try {
            JsonNode envelope = MAPPER.readTree(payload);
            if (envelope == null || !envelope.isObject()) {
                return;
            }
            String origin = envelope.path("nodeId").asText("");
            if (nodeId.equals(origin)) {
                return;
            }
            String tenantId = envelope.path("tenantId").asText("");
            JsonNode event = envelope.get("event");
            if (tenantId.isBlank() || event == null || event.isNull()) {
                log.warn("Dropping simulation task status bus event without tenant isolation fields");
                return;
            }
            String eventTenant = event.path("tenantId").asText("");
            if (!tenantId.equals(eventTenant)) {
                log.warn("Dropping simulation task status bus event with mismatched tenant");
                return;
            }
            TenantId tenant;
            try {
                tenant = TenantId.fromUUID(UUID.fromString(tenantId));
            } catch (RuntimeException e) {
                log.warn("Dropping simulation task status bus event with invalid tenant {}", tenantId);
                return;
            }
            webSocketHandler.sendToTenant(tenant, MAPPER.writeValueAsString(event));
        } catch (Exception e) {
            log.warn("Failed to deliver remote simulation task status event: {}", e.getMessage());
        }
    }

    private void startSubscriber() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        Thread thread = new Thread(this::subscribeLoop, "sim-ws-event-subscriber");
        thread.setDaemon(true);
        subscriberThread = thread;
        thread.start();
    }

    private void subscribeLoop() {
        while (running.get()) {
            Jedis connection = null;
            try {
                connection = redis.newSubscriberConnection();
                subscriberConnection = connection;
                JedisPubSub listener = new JedisPubSub() {
                    @Override
                    public void onMessage(String channel, String message) {
                        if (CHANNEL.equals(channel)) {
                            deliverRemote(message);
                        }
                    }
                };
                subscription = listener;
                connection.subscribe(listener, CHANNEL);
            } catch (RuntimeException e) {
                if (running.get()) {
                    log.debug("Simulation event subscriber reconnecting: {}", e.getMessage());
                }
            } finally {
                subscription = null;
                subscriberConnection = null;
                if (connection != null) {
                    try {
                        connection.close();
                    } catch (RuntimeException ignored) {
                        // closing a dead subscriber connection is best effort
                    }
                }
            }
            if (running.get()) {
                try {
                    Thread.sleep(RECONNECT_DELAY_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    @PreDestroy
    public void close() {
        running.set(false);
        JedisPubSub listener = subscription;
        if (listener != null) {
            try {
                listener.unsubscribe();
            } catch (RuntimeException ignored) {
                // listener may already be disconnected
            }
        }
        Jedis connection = subscriberConnection;
        if (connection != null) {
            try {
                connection.close();
            } catch (RuntimeException ignored) {
                // closing a dead subscriber connection is best effort
            }
        }
        Thread thread = subscriberThread;
        if (thread != null) {
            thread.interrupt();
            subscriberThread = null;
        }
        if (redis != null) {
            redis.close();
        }
    }
}
