// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.dao.SimulationRepository;
import com.sconnect.server.simulation.dao.SimulationRepository.OutboxRow;
import com.sconnect.server.simulation.kafka.CoreSimulationKafkaBridge;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SimulationOutboxRetryServiceTest {

    private static final UUID TASK = UUID.fromString("44444444-4444-4444-4444-444444444444");

    private CoreSimulationProperties properties;
    private SimulationRepository repository;
    private CoreSimulationKafkaBridge kafkaBridge;
    private SimulationOutboxRetryService service;

    @BeforeEach
    void setUp() {
        properties = new CoreSimulationProperties();
        repository = mock(SimulationRepository.class);
        kafkaBridge = mock(CoreSimulationKafkaBridge.class);
        service = new SimulationOutboxRetryService(properties, repository, kafkaBridge);
    }

    private OutboxRow row(int attempt) {
        return new OutboxRow(UUID.randomUUID(), TASK, "sim.task.req", TASK.toString(),
                "{\"taskId\":\"" + TASK + "\"}", "SENDING", attempt, 1L, 1L);
    }

    @Test
    void republishesClaimedRowAndMarksSent() {
        when(repository.claimPendingOutbox(eq(SimulationOutboxRetryService.BATCH_SIZE), anyLong(), anyLong(), anyLong()))
                .thenReturn(List.of(row(0)));
        when(kafkaBridge.publishRequestPayload(TASK.toString(), "{\"taskId\":\"" + TASK + "\"}")).thenReturn(true);

        int sent = service.retryPendingOutbox();

        assertThat(sent).isEqualTo(1);
        verify(repository).updateOutboxStatus(TASK, "SENT", 1);
    }

    @Test
    void publishFailureResetsRowToPendingWithIncrementedAttempt() {
        when(repository.claimPendingOutbox(anyInt(), anyLong(), anyLong(), anyLong()))
                .thenReturn(List.of(row(2)));
        when(kafkaBridge.publishRequestPayload(anyString(), anyString())).thenReturn(false);

        int sent = service.retryPendingOutbox();

        assertThat(sent).isZero();
        verify(repository).updateOutboxStatus(TASK, "PENDING", 3);
    }

    @Test
    void publishExceptionResetsRowToPending() {
        when(repository.claimPendingOutbox(anyInt(), anyLong(), anyLong(), anyLong()))
                .thenReturn(List.of(row(0)));
        when(kafkaBridge.publishRequestPayload(anyString(), anyString()))
                .thenThrow(new IllegalStateException("kafka down"));

        int sent = service.retryPendingOutbox();

        assertThat(sent).isZero();
        verify(repository).updateOutboxStatus(TASK, "PENDING", 1);
    }

    @Test
    void claimFailureIsSwallowed() {
        when(repository.claimPendingOutbox(anyInt(), anyLong(), anyLong(), anyLong()))
                .thenThrow(new IllegalStateException("db down"));

        assertThat(service.retryPendingOutbox()).isZero();
        verify(kafkaBridge, never()).publishRequestPayload(anyString(), anyString());
    }

    @Test
    void kafkaDisabledSkipsClaim() {
        properties.getKafka().setEnabled(false);

        assertThat(service.retryPendingOutbox()).isZero();
        verify(repository, never()).claimPendingOutbox(anyInt(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void emptyClaimReturnsZero() {
        when(repository.claimPendingOutbox(anyInt(), anyLong(), anyLong(), anyLong())).thenReturn(List.of());
        assertThat(service.retryPendingOutbox()).isZero();
    }
}
