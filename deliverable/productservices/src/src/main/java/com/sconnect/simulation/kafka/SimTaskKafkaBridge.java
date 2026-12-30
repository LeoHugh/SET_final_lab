package com.sconnect.simulation.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sconnect.simulation.config.SimulationProperties;
import com.sconnect.simulation.model.SimulationContracts.SimTaskRequestMessage;
import com.sconnect.simulation.model.SimulationContracts.SimTaskResponseMessage;
import com.sconnect.simulation.model.SimulationException;
import com.sconnect.simulation.service.RetryableTaskException;
import com.sconnect.simulation.service.SimTaskOrchestrator;
import com.sconnect.simulation.service.TaskResponsePublisher;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Lazy;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Kafka bridge: consumes {@code sim.task.req} (group simulation-service) and publishes
 * {@code sim.task.res} with Kafka key = taskId, schemaVersion 1.0, single message < 1 MB.
 */
@Component
@ConditionalOnProperty(name = "sc.sim.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class SimTaskKafkaBridge implements TaskResponsePublisher {

    public static final int MAX_MESSAGE_BYTES = 1024 * 1024;
    private static final long SEND_TIMEOUT_SECONDS = 10;

    private static final Logger log = LoggerFactory.getLogger(SimTaskKafkaBridge.class);

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final SimTaskOrchestrator orchestrator;
    private final SimulationProperties properties;

    public SimTaskKafkaBridge(KafkaTemplate<String, String> kafkaTemplate,
                              ObjectMapper objectMapper,
                              @Lazy SimTaskOrchestrator orchestrator,
                              SimulationProperties properties) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.orchestrator = orchestrator;
        this.properties = properties;
    }

    @KafkaListener(
            topics = "${sc.sim.kafka.request-topic:sim.task.req}",
            groupId = "simulation-service",
            concurrency = "${sc.sim.max-concurrent:2}")
    public void onRequestMessage(String payload,
                                 @Header(name = KafkaHeaders.RECEIVED_KEY, required = false) String key,
                                 Acknowledgment acknowledgment) {
        try {
            if (payload == null || payload.isBlank()) {
                log.warn("Ignoring empty sim.task.req payload");
                acknowledgment.acknowledge();
                return;
            }
            if (payload.getBytes(StandardCharsets.UTF_8).length >= MAX_MESSAGE_BYTES) {
                log.error("Rejecting sim.task.req payload exceeding 1 MB");
                acknowledgment.acknowledge();
                return;
            }
            SimTaskRequestMessage request = objectMapper.readValue(payload, SimTaskRequestMessage.class);
            if (key != null && request.taskId() != null && !key.equals(request.taskId())) {
                log.warn("Kafka key {} does not match payload taskId {}", key, request.taskId());
            }
            orchestrator.handleRequest(request);
            acknowledgment.acknowledge();
        } catch (JsonProcessingException e) {
            log.error("Malformed sim.task.req payload: {}", e.getOriginalMessage());
            acknowledgment.acknowledge();
        } catch (RetryableTaskException e) {
            // Another replica owns the task or shared state is briefly unavailable: never ack early,
            // leave the record unacknowledged so Kafka redelivers and the taskId claim keeps it idempotent.
            log.warn("sim.task.req delivery deferred for redelivery: {}", e.getMessage());
            throw e;
        } catch (SimulationException e) {
            if (e.isRetryable()) {
                log.warn("Retryable simulation failure, leaving message unacknowledged: {}", e.getMessage());
                throw e;
            }
            // Deterministic contract violation: retrying can never succeed, acknowledge to avoid a poison pill.
            log.error("Non-retryable simulation failure ({}), acknowledging: {}", e.getCode(), e.getMessage());
            acknowledgment.acknowledge();
        } catch (RuntimeException e) {
            // Transient failure (publish / shared Redis / unexpected): do NOT acknowledge. Redelivery is
            // idempotent by taskId (terminal replay or in-flight claim), so no work is lost or duplicated.
            log.error("Simulation task handling failed, leaving message unacknowledged: {}", e.getMessage());
            throw e;
        }
    }

    @Override
    public void publish(SimTaskResponseMessage message) {
        try {
            String json = objectMapper.writeValueAsString(message);
            if (json.getBytes(StandardCharsets.UTF_8).length >= MAX_MESSAGE_BYTES) {
                throw new IllegalStateException("sim.task.res message exceeds 1 MB");
            }
            ProducerRecord<String, String> record = new ProducerRecord<>(
                    properties.getKafka().getResponseTopic(),
                    message.taskId(),
                    json);
            addHeader(record, "x-sc-schema-version", message.schemaVersion());
            addHeader(record, "x-sc-message-id", message.messageId());
            addHeader(record, "x-sc-task-id", message.taskId());
            addHeader(record, "x-sc-tenant-id", message.tenantId());
            addHeader(record, "x-sc-trace-id", message.traceId());
            kafkaTemplate.send(record).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing simulation task response", e);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to publish simulation task response", e);
        }
    }

    private static void addHeader(ProducerRecord<String, String> record, String name, String value) {
        if (value != null) {
            record.headers().add(name, value.getBytes(StandardCharsets.UTF_8));
        }
    }
}
