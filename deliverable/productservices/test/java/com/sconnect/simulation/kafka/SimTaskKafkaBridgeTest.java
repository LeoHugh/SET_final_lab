package com.sconnect.simulation.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sconnect.simulation.config.SimulationProperties;
import com.sconnect.simulation.model.SimulationContracts.EngineMetadata;
import com.sconnect.simulation.model.SimulationContracts.SimTaskRequestMessage;
import com.sconnect.simulation.model.SimulationContracts.SimTaskResponseMessage;
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskStatus;
import com.sconnect.simulation.model.SimulationException;
import com.sconnect.simulation.service.RetryableTaskException;
import com.sconnect.simulation.service.SimTaskOrchestrator;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class SimTaskKafkaBridgeTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @SuppressWarnings("unchecked")
    private KafkaTemplate<String, String> kafkaTemplate() {
        KafkaTemplate<String, String> template = mock(KafkaTemplate.class);
        doReturn(CompletableFuture.completedFuture(null)).when(template).send(any(ProducerRecord.class));
        return template;
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishSendsKeyedJsonWithSchemaVersionAndContractHeaders() {
        KafkaTemplate<String, String> template = kafkaTemplate();
        SimTaskOrchestrator orchestrator = mock(SimTaskOrchestrator.class);
        SimTaskKafkaBridge bridge = new SimTaskKafkaBridge(template, objectMapper, orchestrator, new SimulationProperties());
        SimTaskResponseMessage message = new SimTaskResponseMessage(
                "1.0",
                "cccccccc-1111-4222-8333-dddddddddddd",
                "2b9c9c33-0d4e-4f7f-9d8e-9c0a1b2c3d4e",
                "11111111-1111-4111-8111-111111111111",
                "4bf92f3577b34da6a3ce929d0e0e4736",
                1,
                SimulationTaskStatus.SUCCEEDED,
                100,
                "2026-12-22T08:00:02Z",
                "2026-12-22T08:00:01Z",
                "2026-12-22T08:00:02Z",
                1000L,
                new EngineMetadata("7.5.0", "open-loadflow", "3.0.2", "25"),
                null,
                null);

        bridge.publish(message);

        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(template).send(captor.capture());
        ProducerRecord<String, String> record = captor.getValue();
        assertThat(record.topic()).isEqualTo("sim.task.res");
        assertThat(record.key()).isEqualTo(message.taskId());
        assertThat(record.value()).contains("\"schemaVersion\":\"1.0\"");
        assertThat(record.value()).contains("\"status\":\"SUCCEEDED\"");
        assertThat(record.headers().lastHeader("x-sc-schema-version")).isNotNull();
        assertThat(new String(record.headers().lastHeader("x-sc-schema-version").value(), StandardCharsets.UTF_8))
                .isEqualTo("1.0");
        assertThat(record.headers().lastHeader("x-sc-task-id")).isNotNull();
    }

    @Test
    void validRequestIsDelegatedAndAcknowledged() throws Exception {
        SimTaskOrchestrator orchestrator = mock(SimTaskOrchestrator.class);
        SimTaskKafkaBridge bridge = new SimTaskKafkaBridge(kafkaTemplate(), objectMapper, orchestrator, new SimulationProperties());
        Acknowledgment acknowledgment = mock(Acknowledgment.class);
        SimTaskRequestMessage request = objectMapper.readValue(
                "{\"schemaVersion\":\"1.0\",\"messageId\":\"aaaaaaaa-1111-4222-8333-bbbbbbbbbbbb\","
                        + "\"taskId\":\"2b9c9c33-0d4e-4f7f-9d8e-9c0a1b2c3d4e\","
                        + "\"tenantId\":\"11111111-1111-4111-8111-111111111111\","
                        + "\"requestedBy\":\"22222222-2222-4222-8222-222222222222\","
                        + "\"traceId\":\"trace\",\"attempt\":1,\"createdAt\":\"2026-12-22T08:00:00Z\","
                        + "\"taskType\":\"LOAD_FLOW\","
                        + "\"model\":{\"modelId\":\"m\",\"sourceType\":\"BUILT_IN\",\"format\":\"XIIDM\","
                        + "\"builtInCase\":\"IEEE_14\",\"objectKey\":\"simulation/models/t/m/model.xiidm\","
                        + "\"sha256\":\"" + "a".repeat(64) + "\",\"sizeBytes\":100},"
                        + "\"parameters\":{\"mode\":\"AC\"}}",
                SimTaskRequestMessage.class);

        bridge.onRequestMessage(objectMapper.writeValueAsString(request), request.taskId(), acknowledgment);

        verify(orchestrator).handleRequest(request);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void malformedPayloadIsAcknowledgedWithoutInvokingOrchestrator() {
        SimTaskOrchestrator orchestrator = mock(SimTaskOrchestrator.class);
        SimTaskKafkaBridge bridge = new SimTaskKafkaBridge(kafkaTemplate(), objectMapper, orchestrator, new SimulationProperties());
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        bridge.onRequestMessage("{not-json", "key", acknowledgment);

        verify(orchestrator, never()).handleRequest(any());
        verify(acknowledgment).acknowledge();
    }

    private SimTaskRequestMessage validRequest() throws Exception {
        return objectMapper.readValue(
                "{\"schemaVersion\":\"1.0\",\"messageId\":\"aaaaaaaa-1111-4222-8333-bbbbbbbbbbbb\","
                        + "\"taskId\":\"2b9c9c33-0d4e-4f7f-9d8e-9c0a1b2c3d4e\","
                        + "\"tenantId\":\"11111111-1111-4111-8111-111111111111\","
                        + "\"requestedBy\":\"22222222-2222-4222-8222-222222222222\","
                        + "\"traceId\":\"trace\",\"attempt\":1,\"createdAt\":\"2026-12-30T00:00:00Z\","
                        + "\"taskType\":\"LOAD_FLOW\","
                        + "\"model\":{\"modelId\":\"m\",\"sourceType\":\"BUILT_IN\",\"format\":\"XIIDM\","
                        + "\"builtInCase\":\"IEEE_14\",\"objectKey\":\"simulation/models/t/m/model.xiidm\","
                        + "\"sha256\":\"" + "a".repeat(64) + "\",\"sizeBytes\":100},"
                        + "\"parameters\":{\"mode\":\"AC\"}}",
                SimTaskRequestMessage.class);
    }

    @Test
    void transientFailureIsNotAcknowledgedSoKafkaRedelivers() throws Exception {
        SimTaskOrchestrator orchestrator = mock(SimTaskOrchestrator.class);
        SimTaskKafkaBridge bridge = new SimTaskKafkaBridge(kafkaTemplate(), objectMapper, orchestrator, new SimulationProperties());
        Acknowledgment acknowledgment = mock(Acknowledgment.class);
        SimTaskRequestMessage request = validRequest();
        doThrow(new IllegalStateException("sim-redis unavailable")).when(orchestrator).handleRequest(any());

        assertThatThrownBy(() -> bridge.onRequestMessage(objectMapper.writeValueAsString(request),
                request.taskId(), acknowledgment)).isInstanceOf(IllegalStateException.class);
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    void retryableInFlightClaimConflictIsNotAcknowledged() throws Exception {
        SimTaskOrchestrator orchestrator = mock(SimTaskOrchestrator.class);
        SimTaskKafkaBridge bridge = new SimTaskKafkaBridge(kafkaTemplate(), objectMapper, orchestrator, new SimulationProperties());
        Acknowledgment acknowledgment = mock(Acknowledgment.class);
        SimTaskRequestMessage request = validRequest();
        doThrow(new RetryableTaskException("task is executing on another instance"))
                .when(orchestrator).handleRequest(any());

        assertThatThrownBy(() -> bridge.onRequestMessage(objectMapper.writeValueAsString(request),
                request.taskId(), acknowledgment)).isInstanceOf(RetryableTaskException.class);
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    void nonRetryableContractViolationIsAcknowledgedWithoutPoisonPillLoop() throws Exception {
        SimTaskOrchestrator orchestrator = mock(SimTaskOrchestrator.class);
        SimTaskKafkaBridge bridge = new SimTaskKafkaBridge(kafkaTemplate(), objectMapper, orchestrator, new SimulationProperties());
        Acknowledgment acknowledgment = mock(Acknowledgment.class);
        SimTaskRequestMessage request = validRequest();
        doThrow(new SimulationException("SIM-400-001", "taskId is required", false, "INVALID_MODEL", java.util.Map.of()))
                .when(orchestrator).handleRequest(any());

        bridge.onRequestMessage(objectMapper.writeValueAsString(request), request.taskId(), acknowledgment);

        verify(acknowledgment).acknowledge();
    }
}
