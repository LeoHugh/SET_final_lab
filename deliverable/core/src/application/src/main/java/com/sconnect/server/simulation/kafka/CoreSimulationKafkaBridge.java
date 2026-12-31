// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.kafka;

import com.sconnect.server.queue.util.ScCoreComponent;
import com.sconnect.common.util.JacksonUtil;
import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimTaskRequestMessage;
import com.sconnect.server.simulation.service.SimulationOrchestrationService;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.errors.WakeupException;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

/**
 * Core side of the simulation Kafka bus. Publishes {@code sim.task.req} with
 * {@code acks=all}, idempotent producer, key=taskId and schemaVersion 1.0; a single background
 * consumer in group {@code core-simulation-result} feeds {@code sim.task.res} into the
 * orchestration service. Started and stopped by {@code simulation.kafka.enabled}.
 */
@ScCoreComponent
@Component
public class CoreSimulationKafkaBridge implements SmartLifecycle {

    public static final String SCHEMA_VERSION = "1.0";

    private static final Logger log = LoggerFactory.getLogger(CoreSimulationKafkaBridge.class);
    private static final Duration POLL_TIMEOUT = Duration.ofMillis(500);
    private static final long SEND_TIMEOUT_SECONDS = 10;

    private final CoreSimulationProperties properties;
    private final ObjectProvider<SimulationOrchestrationService> orchestrationServiceProvider;

    private volatile KafkaProducer<String, String> producer;
    private volatile KafkaConsumer<String, String> consumer;
    private volatile Thread consumerThread;
    private volatile boolean running;

    public CoreSimulationKafkaBridge(CoreSimulationProperties properties,
                                     ObjectProvider<SimulationOrchestrationService> orchestrationServiceProvider) {
        this.properties = properties;
        this.orchestrationServiceProvider = orchestrationServiceProvider;
    }

    @Override
    public synchronized void start() {
        if (running || !properties.getKafka().isEnabled()) {
            return;
        }
        try {
            producer = createProducer();
            consumer = createConsumer();
            consumer.subscribe(List.of(properties.getKafka().getResponseTopic()));
        } catch (RuntimeException e) {
            log.error("Failed to start simulation Kafka bridge: {}", e.getMessage());
            closeQuietly();
            return;
        }
        running = true;
        consumerThread = new Thread(this::consumeLoop, "simulation-result-consumer");
        consumerThread.setDaemon(true);
        consumerThread.start();
        log.info("Simulation Kafka bridge started (requestTopic={}, responseTopic={})",
                properties.getKafka().getRequestTopic(), properties.getKafka().getResponseTopic());
    }

    @Override
    public synchronized void stop() {
        if (!running && producer == null && consumer == null) {
            return;
        }
        running = false;
        KafkaConsumer<String, String> currentConsumer = consumer;
        if (currentConsumer != null) {
            currentConsumer.wakeup();
        }
        Thread thread = consumerThread;
        if (thread != null) {
            try {
                thread.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            consumerThread = null;
        }
        closeQuietly();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return 0;
    }

    public boolean publishTaskRequest(SimTaskRequestMessage message) {
        if (message == null || message.taskId() == null) {
            return false;
        }
        if (!properties.getKafka().isEnabled()) {
            log.debug("Simulation Kafka disabled; skipping publish for task {}", message.taskId());
            return false;
        }
        KafkaProducer<String, String> current = producer;
        if (current == null) {
            start();
            current = producer;
        }
        if (current == null) {
            log.error("Simulation Kafka producer is not available");
            return false;
        }
        try {
            String json = JacksonUtil.writeValueAsString(message);
            ProducerRecord<String, String> record = new ProducerRecord<>(
                    properties.getKafka().getRequestTopic(), message.taskId(), json);
            addHeader(record, "x-sc-schema-version", message.schemaVersion());
            addHeader(record, "x-sc-message-id", message.messageId());
            addHeader(record, "x-sc-task-id", message.taskId());
            addHeader(record, "x-sc-tenant-id", message.tenantId());
            addHeader(record, "x-sc-trace-id", message.traceId());
            current.send(record).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Interrupted while publishing sim.task.req for task {}", message.taskId());
            return false;
        } catch (Exception e) {
            log.error("Failed to publish sim.task.req for task {}: {}", message.taskId(), e.getMessage());
            return false;
        }
    }

    /**
     * Sprint 4 / AC-21-6: republishes a persisted outbox payload verbatim with key = taskId so an
     * unsent row can be recovered by any live core without re-serialising the task request.
     */
    public boolean publishRequestPayload(String taskId, String payloadJson) {
        if (taskId == null || taskId.isBlank() || payloadJson == null || payloadJson.isBlank()) {
            return false;
        }
        if (!properties.getKafka().isEnabled()) {
            log.debug("Simulation Kafka disabled; skipping outbox republish for task {}", taskId);
            return false;
        }
        KafkaProducer<String, String> current = producer;
        if (current == null) {
            start();
            current = producer;
        }
        if (current == null) {
            log.error("Simulation Kafka producer is not available");
            return false;
        }
        try {
            ProducerRecord<String, String> record = new ProducerRecord<>(
                    properties.getKafka().getRequestTopic(), taskId, payloadJson);
            addHeader(record, "x-sc-schema-version", SCHEMA_VERSION);
            addHeader(record, "x-sc-task-id", taskId);
            current.send(record).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Interrupted while republishing outbox sim.task.req for task {}", taskId);
            return false;
        } catch (Exception e) {
            log.error("Failed to republish outbox sim.task.req for task {}: {}", taskId, e.getMessage());
            return false;
        }
    }

    void handleRecord(ConsumerRecord<String, String> record) {
        try {
            orchestrationServiceProvider.getObject().handleTaskResponse(record.value());
        } catch (RuntimeException e) {
            log.error("Failed to handle sim.task.res message: {}", e.getMessage());
        }
    }

    private void consumeLoop() {
        while (running) {
            KafkaConsumer<String, String> current = consumer;
            if (current == null) {
                return;
            }
            try {
                ConsumerRecords<String, String> records = current.poll(POLL_TIMEOUT);
                for (ConsumerRecord<String, String> record : records) {
                    handleRecord(record);
                }
            } catch (WakeupException e) {
                if (running) {
                    log.warn("Simulation result consumer was woken up unexpectedly");
                }
                return;
            } catch (RuntimeException e) {
                if (running) {
                    log.error("Simulation result consumer error: {}", e.getMessage());
                }
            }
        }
    }

    protected KafkaProducer<String, String> createProducer() {
        Properties props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, properties.getKafka().getBootstrapServers());
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        props.put(ProducerConfig.RETRIES_CONFIG, Integer.MAX_VALUE);
        props.put(ProducerConfig.CLIENT_ID_CONFIG, "core-simulation-producer");
        return new KafkaProducer<>(props);
    }

    protected KafkaConsumer<String, String> createConsumer() {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, properties.getKafka().getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, properties.getKafka().getConsumerGroup());
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, true);
        props.put(ConsumerConfig.CLIENT_ID_CONFIG, "core-simulation-consumer");
        return new KafkaConsumer<>(props);
    }

    private static void addHeader(ProducerRecord<String, String> record, String name, String value) {
        if (value != null) {
            record.headers().add(name, value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private void closeQuietly() {
        KafkaConsumer<String, String> currentConsumer = consumer;
        if (currentConsumer != null) {
            try {
                currentConsumer.close();
            } catch (RuntimeException e) {
                log.debug("Error closing simulation Kafka consumer: {}", e.getMessage());
            }
            consumer = null;
        }
        KafkaProducer<String, String> currentProducer = producer;
        if (currentProducer != null) {
            try {
                currentProducer.close();
            } catch (RuntimeException e) {
                log.debug("Error closing simulation Kafka producer: {}", e.getMessage());
            }
            producer = null;
        }
    }
}
