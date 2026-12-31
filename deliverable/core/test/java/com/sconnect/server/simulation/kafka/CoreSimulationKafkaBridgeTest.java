// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.kafka;

import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimTaskRequestMessage;
import com.sconnect.server.simulation.service.SimulationOrchestrationService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.errors.WakeupException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Sprint 4 (4.4.5) unit tests for {@link CoreSimulationKafkaBridge}: sim.task.req publishing with
 * schema headers, retry/exception handling on send and outbox republish, and sim.task.res
 * consumption/deserialization feeding the orchestration service.
 */
class CoreSimulationKafkaBridgeTest {

    private static final String REQUEST_TOPIC = "sim.task.req";
    private static final String RESPONSE_TOPIC = "sim.task.res";

    @AfterEach
    void clearInterruptFlag() {
        Thread.interrupted();
    }

    private static CoreSimulationProperties enabledProperties() {
        CoreSimulationProperties properties = new CoreSimulationProperties();
        properties.getKafka().setEnabled(true);
        properties.getKafka().setRequestTopic(REQUEST_TOPIC);
        properties.getKafka().setResponseTopic(RESPONSE_TOPIC);
        properties.getKafka().setConsumerGroup("core-simulation-result");
        properties.getKafka().setBootstrapServers("localhost:9092");
        return properties;
    }

    private static ObjectProvider<SimulationOrchestrationService> provider(SimulationOrchestrationService service) {
        @SuppressWarnings("unchecked")
        ObjectProvider<SimulationOrchestrationService> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(service);
        return provider;
    }

    private static SimTaskRequestMessage requestMessage() {
        return new SimTaskRequestMessage(
                "1.0",
                "msg-1",
                "44444444-4444-4444-4444-444444444444",
                "33333333-3333-3333-3333-333333333333",
                "user-1",
                "trace-1",
                1,
                "2026-12-31T00:00:00Z",
                null,
                null,
                null);
    }

    @SuppressWarnings("unchecked")
    private static <T> T readField(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return (T) field.get(target);
    }

    private static void writeField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static KafkaProducer<String, String> okProducer() {
        @SuppressWarnings("unchecked")
        KafkaProducer<String, String> producer = mock(KafkaProducer.class);
        doReturn(CompletableFuture.completedFuture(null)).when(producer).send(any(ProducerRecord.class));
        return producer;
    }

    // --- publishTaskRequest ---

    @Test
    void publishTaskRequestRejectsNullOrMissingTaskId() {
        CoreSimulationKafkaBridge bridge = new CoreSimulationKafkaBridge(enabledProperties(), provider(null));
        assertThat(bridge.publishTaskRequest(null)).isFalse();
        SimTaskRequestMessage noTaskId = new SimTaskRequestMessage(
                "1.0", "msg-2", null, "tenant", "user", "trace", 1, "now", null, null, null);
        assertThat(bridge.publishTaskRequest(noTaskId)).isFalse();
    }

    @Test
    void publishTaskRequestSkipsWhenKafkaDisabled() {
        CoreSimulationProperties properties = enabledProperties();
        properties.getKafka().setEnabled(false);
        CoreSimulationKafkaBridge bridge = new CoreSimulationKafkaBridge(properties, provider(null));
        assertThat(bridge.publishTaskRequest(requestMessage())).isFalse();
    }

    @Test
    void publishTaskRequestSendsKeyTaskIdJsonAndSchemaHeaders() throws Exception {
        CoreSimulationKafkaBridge bridge = new CoreSimulationKafkaBridge(enabledProperties(), provider(null));
        KafkaProducer<String, String> producer = okProducer();
        writeField(bridge, "producer", producer);
        SimTaskRequestMessage message = requestMessage();

        assertThat(bridge.publishTaskRequest(message)).isTrue();

        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(producer).send(captor.capture());
        ProducerRecord<String, String> record = captor.getValue();
        assertThat(record.topic()).isEqualTo(REQUEST_TOPIC);
        assertThat(record.key()).isEqualTo(message.taskId());
        assertThat(record.value()).contains("\"taskId\":\"" + message.taskId() + "\"")
                .contains("\"schemaVersion\":\"1.0\"");
        assertThat(header(record, "x-sc-schema-version")).isEqualTo("1.0");
        assertThat(header(record, "x-sc-message-id")).isEqualTo("msg-1");
        assertThat(header(record, "x-sc-task-id")).isEqualTo(message.taskId());
        assertThat(header(record, "x-sc-tenant-id")).isEqualTo(message.tenantId());
        assertThat(header(record, "x-sc-trace-id")).isEqualTo("trace-1");
    }

    @Test
    void publishTaskRequestOmitsHeadersForNullFields() throws Exception {
        CoreSimulationKafkaBridge bridge = new CoreSimulationKafkaBridge(enabledProperties(), provider(null));
        KafkaProducer<String, String> producer = okProducer();
        writeField(bridge, "producer", producer);
        SimTaskRequestMessage message = new SimTaskRequestMessage(
                null, null, "task-1", null, null, null, 0, "now", null, null, null);

        assertThat(bridge.publishTaskRequest(message)).isTrue();

        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(producer).send(captor.capture());
        ProducerRecord<String, String> record = captor.getValue();
        assertThat(header(record, "x-sc-schema-version")).isNull();
        assertThat(header(record, "x-sc-task-id")).isEqualTo("task-1");
    }

    @Test
    void publishTaskRequestReturnsFalseWhenSendFailsOrInterrupted() throws Exception {
        CoreSimulationKafkaBridge bridge = new CoreSimulationKafkaBridge(enabledProperties(), provider(null));
        @SuppressWarnings("unchecked")
        KafkaProducer<String, String> producer = mock(KafkaProducer.class);
        writeField(bridge, "producer", producer);

        Future<Object> failed = mock(Future.class);
        when(failed.get(org.mockito.ArgumentMatchers.anyLong(), any(java.util.concurrent.TimeUnit.class)))
                .thenThrow(new ExecutionException(new KafkaException("broker down")));
        doReturn(failed).when(producer).send(any(ProducerRecord.class));
        assertThat(bridge.publishTaskRequest(requestMessage())).isFalse();

        Future<Object> interrupted = mock(Future.class);
        when(interrupted.get(org.mockito.ArgumentMatchers.anyLong(), any(java.util.concurrent.TimeUnit.class)))
                .thenThrow(new InterruptedException("interrupted"));
        doReturn(interrupted).when(producer).send(any(ProducerRecord.class));
        assertThat(bridge.publishTaskRequest(requestMessage())).isFalse();
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        Thread.interrupted();

        doThrow(new RuntimeException("serialization failure")).when(producer).send(any(ProducerRecord.class));
        assertThat(bridge.publishTaskRequest(requestMessage())).isFalse();
    }

    @Test
    void publishTaskRequestStartsBridgeWhenProducerMissingAndFailsWhenStillUnavailable() {
        CoreSimulationProperties properties = enabledProperties();
        // createProducer/createConsumer return null -> start() fails and closes quietly
        CoreSimulationKafkaBridge bridge = new CoreSimulationKafkaBridge(properties, provider(null)) {
            @Override
            protected KafkaProducer<String, String> createProducer() {
                return null;
            }

            @Override
            protected KafkaConsumer<String, String> createConsumer() {
                return null;
            }
        };
        assertThat(bridge.isRunning()).isFalse();
        assertThat(bridge.publishTaskRequest(requestMessage())).isFalse();
        assertThat(bridge.isRunning()).isFalse();
    }

    @Test
    void publishRequestPayloadRepublishesVerbatimWithTaskIdKey() throws Exception {
        CoreSimulationKafkaBridge bridge = new CoreSimulationKafkaBridge(enabledProperties(), provider(null));
        KafkaProducer<String, String> producer = okProducer();
        writeField(bridge, "producer", producer);
        String payload = "{\"taskId\":\"task-9\",\"raw\":true}";

        assertThat(bridge.publishRequestPayload("task-9", payload)).isTrue();

        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(producer).send(captor.capture());
        ProducerRecord<String, String> record = captor.getValue();
        assertThat(record.topic()).isEqualTo(REQUEST_TOPIC);
        assertThat(record.key()).isEqualTo("task-9");
        assertThat(record.value()).isEqualTo(payload);
        assertThat(header(record, "x-sc-schema-version")).isEqualTo(CoreSimulationKafkaBridge.SCHEMA_VERSION);
        assertThat(header(record, "x-sc-task-id")).isEqualTo("task-9");
    }

    @Test
    void publishRequestPayloadRejectsInvalidInputAndDisabledOrFailingSends() throws Exception {
        CoreSimulationKafkaBridge bridge = new CoreSimulationKafkaBridge(enabledProperties(), provider(null));
        assertThat(bridge.publishRequestPayload(null, "{}")).isFalse();
        assertThat(bridge.publishRequestPayload("  ", "{}")).isFalse();
        assertThat(bridge.publishRequestPayload("task-1", null)).isFalse();
        assertThat(bridge.publishRequestPayload("task-1", "  ")).isFalse();

        CoreSimulationProperties disabledProps = enabledProperties();
        disabledProps.getKafka().setEnabled(false);
        CoreSimulationKafkaBridge disabled = new CoreSimulationKafkaBridge(disabledProps, provider(null));
        assertThat(disabled.publishRequestPayload("task-1", "{}")).isFalse();

        @SuppressWarnings("unchecked")
        KafkaProducer<String, String> producer = mock(KafkaProducer.class);
        writeField(bridge, "producer", producer);
        Future<Object> failed = mock(Future.class);
        when(failed.get(org.mockito.ArgumentMatchers.anyLong(), any(java.util.concurrent.TimeUnit.class)))
                .thenThrow(new ExecutionException(new KafkaException("timeout")));
        doReturn(failed).when(producer).send(any(ProducerRecord.class));
        assertThat(bridge.publishRequestPayload("task-1", "{}")).isFalse();

        Future<Object> interrupted = mock(Future.class);
        when(interrupted.get(org.mockito.ArgumentMatchers.anyLong(), any(java.util.concurrent.TimeUnit.class)))
                .thenThrow(new InterruptedException("interrupted"));
        doReturn(interrupted).when(producer).send(any(ProducerRecord.class));
        assertThat(bridge.publishRequestPayload("task-1", "{}")).isFalse();
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        Thread.interrupted();

        doThrow(new RuntimeException("send failure")).when(producer).send(any(ProducerRecord.class));
        assertThat(bridge.publishRequestPayload("task-1", "{}")).isFalse();
    }

    @Test
    void publishRequestPayloadStartsBridgeWhenProducerMissingAndFailsWhenUnavailable() {
        CoreSimulationKafkaBridge bridge = new CoreSimulationKafkaBridge(enabledProperties(), provider(null)) {
            @Override
            protected KafkaProducer<String, String> createProducer() {
                return null;
            }

            @Override
            protected KafkaConsumer<String, String> createConsumer() {
                return null;
            }
        };
        assertThat(bridge.publishRequestPayload("task-1", "{}")).isFalse();
    }

    // --- sim.task.res consumption / deserialization ---

    @Test
    void handleRecordFeedsPayloadToOrchestrationService() {
        SimulationOrchestrationService orchestration = mock(SimulationOrchestrationService.class);
        when(orchestration.handleTaskResponse(anyString())).thenReturn(true);
        CoreSimulationKafkaBridge bridge = new CoreSimulationKafkaBridge(enabledProperties(), provider(orchestration));
        ConsumerRecord<String, String> record =
                new ConsumerRecord<>(RESPONSE_TOPIC, 0, 0L, "task-1", "{\"taskId\":\"task-1\"}");

        bridge.handleRecord(record);

        verify(orchestration).handleTaskResponse("{\"taskId\":\"task-1\"}");
    }

    @Test
    void handleRecordSwallowsMalformedPayloadRuntimeException() {
        SimulationOrchestrationService orchestration = mock(SimulationOrchestrationService.class);
        when(orchestration.handleTaskResponse(anyString())).thenThrow(new IllegalArgumentException("bad json"));
        CoreSimulationKafkaBridge bridge = new CoreSimulationKafkaBridge(enabledProperties(), provider(orchestration));
        ConsumerRecord<String, String> record = new ConsumerRecord<>(RESPONSE_TOPIC, 0, 1L, "task-2", "not-json");

        bridge.handleRecord(record);

        verify(orchestration).handleTaskResponse("not-json");
    }

    @Test
    void handleRecordSwallowsMissingOrchestrationService() {
        CoreSimulationKafkaBridge bridge = new CoreSimulationKafkaBridge(enabledProperties(), provider(null));
        ConsumerRecord<String, String> record = new ConsumerRecord<>(RESPONSE_TOPIC, 0, 2L, "task-3", "{}");

        // provider returns null -> NullPointerException caught and logged, never propagated
        bridge.handleRecord(record);
    }

    // --- lifecycle ---

    @Test
    void lifecycleStartsConsumesRecordsStopsAndClosesResources() throws Exception {
        SimulationOrchestrationService orchestration = mock(SimulationOrchestrationService.class);
        @SuppressWarnings("unchecked")
        KafkaProducer<String, String> producer = mock(KafkaProducer.class);
        @SuppressWarnings("unchecked")
        KafkaConsumer<String, String> consumer = mock(KafkaConsumer.class);
        @SuppressWarnings("unchecked")
        ConsumerRecords<String, String> records = mock(ConsumerRecords.class);
        ConsumerRecord<String, String> record =
                new ConsumerRecord<>(RESPONSE_TOPIC, 0, 0L, "task-1", "{\"taskId\":\"task-1\"}");
        when(records.iterator()).thenReturn(List.of(record).iterator());
        when(consumer.poll(any(java.time.Duration.class)))
                .thenReturn(records)
                .thenThrow(new WakeupException());

        CoreSimulationKafkaBridge bridge = new CoreSimulationKafkaBridge(enabledProperties(), provider(orchestration)) {
            @Override
            protected KafkaProducer<String, String> createProducer() {
                return producer;
            }

            @Override
            protected KafkaConsumer<String, String> createConsumer() {
                return consumer;
            }
        };

        bridge.start();
        assertThat(bridge.isRunning()).isTrue();
        assertThat(bridge.getPhase()).isZero();
        // start is idempotent while running
        bridge.start();

        long deadline = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < deadline) {
            try {
                verify(orchestration).handleTaskResponse("{\"taskId\":\"task-1\"}");
                break;
            } catch (AssertionError ignored) {
                Thread.sleep(20);
            }
        }

        bridge.stop();
        assertThat(bridge.isRunning()).isFalse();
        verify(consumer).subscribe(List.of(RESPONSE_TOPIC));
        verify(consumer).wakeup();
        verify(consumer).close();
        verify(producer).close();
        // second stop without resources is a no-op
        bridge.stop();
    }

    @Test
    void startIsSkippedWhenKafkaDisabled() {
        CoreSimulationProperties properties = enabledProperties();
        properties.getKafka().setEnabled(false);
        CoreSimulationKafkaBridge bridge = new CoreSimulationKafkaBridge(properties, provider(null)) {
            @Override
            protected KafkaProducer<String, String> createProducer() {
                throw new AssertionError("producer must not be created when disabled");
            }

            @Override
            protected KafkaConsumer<String, String> createConsumer() {
                throw new AssertionError("consumer must not be created when disabled");
            }
        };
        bridge.start();
        assertThat(bridge.isRunning()).isFalse();
        bridge.stop();
    }

    @Test
    void startFailureClosesResourcesAndLeavesBridgeStopped() {
        @SuppressWarnings("unchecked")
        KafkaProducer<String, String> producer = mock(KafkaProducer.class);
        @SuppressWarnings("unchecked")
        KafkaConsumer<String, String> consumer = mock(KafkaConsumer.class);
        doThrow(new RuntimeException("subscribe failed")).when(consumer).subscribe(any(List.class));
        CoreSimulationKafkaBridge bridge = new CoreSimulationKafkaBridge(enabledProperties(), provider(null)) {
            @Override
            protected KafkaProducer<String, String> createProducer() {
                return producer;
            }

            @Override
            protected KafkaConsumer<String, String> createConsumer() {
                return consumer;
            }
        };

        bridge.start();

        assertThat(bridge.isRunning()).isFalse();
        verify(consumer, org.mockito.Mockito.atLeastOnce()).close();
        verify(producer, org.mockito.Mockito.atLeastOnce()).close();
        assertThat(bridge.publishTaskRequest(requestMessage())).isFalse();
    }

    @Test
    void consumeLoopExitsWhenConsumerNullAndHandlesPollErrors() throws Exception {
        @SuppressWarnings("unchecked")
        KafkaConsumer<String, String> consumer = mock(KafkaConsumer.class);
        when(consumer.poll(any(java.time.Duration.class)))
                .thenThrow(new RuntimeException("transient poll error"))
                .thenThrow(new WakeupException());
        CoreSimulationKafkaBridge bridge = new CoreSimulationKafkaBridge(enabledProperties(), provider(null)) {
            @Override
            protected KafkaProducer<String, String> createProducer() {
                return mock(KafkaProducer.class);
            }

            @Override
            protected KafkaConsumer<String, String> createConsumer() {
                return consumer;
            }
        };

        bridge.start();
        verify(consumer, org.mockito.Mockito.timeout(2000).times(2)).poll(any(java.time.Duration.class));
        // WakeupException terminates the consume loop even though running is still true
        assertThat(bridge.isRunning()).isTrue();
        bridge.stop();
        assertThat(bridge.isRunning()).isFalse();
        verify(consumer).close();
    }

    private static String header(ProducerRecord<String, String> record, String name) {
        if (record.headers().lastHeader(name) == null) {
            return null;
        }
        return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }
}
