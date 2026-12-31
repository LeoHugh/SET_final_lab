// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.queue.util.ScCoreComponent;
import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.dao.SimulationRepository;
import com.sconnect.server.simulation.dao.SimulationRepository.OutboxRow;
import com.sconnect.server.simulation.kafka.CoreSimulationKafkaBridge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Sprint 4 (4.4.5) PBI-21 / AC-21-6: at-least-once recovery of unsent {@code simulation_outbox} rows.
 * Rows are claimed with {@code FOR UPDATE SKIP LOCKED} so two cores never republish the same row at
 * the same time; publish happens after the claim transaction commits and the row is marked
 * {@code SENT} on success or back to {@code PENDING} (attempt incremented) on failure. Kafka
 * consumers de-duplicate by {@code taskId}, so no task is ever created twice.
 */
@ScCoreComponent
@Service
public class SimulationOutboxRetryService {

    public static final int BATCH_SIZE = 20;
    public static final long PENDING_GRACE_MS = 500L;
    public static final long SENDING_STALE_MS = 5000L;

    private static final Logger log = LoggerFactory.getLogger(SimulationOutboxRetryService.class);

    private final CoreSimulationProperties properties;
    private final SimulationRepository repository;
    private final CoreSimulationKafkaBridge kafkaBridge;

    @Autowired
    public SimulationOutboxRetryService(CoreSimulationProperties properties,
                                        SimulationRepository repository,
                                        CoreSimulationKafkaBridge kafkaBridge) {
        this.properties = properties;
        this.repository = repository;
        this.kafkaBridge = kafkaBridge;
    }

    @Scheduled(fixedDelayString = "${sc.sim.outbox-retry-ms:5000}")
    public int retryPendingOutbox() {
        if (properties == null || properties.getKafka() == null || !properties.getKafka().isEnabled()) {
            return 0;
        }
        List<OutboxRow> claimed;
        long now = System.currentTimeMillis();
        try {
            claimed = repository.claimPendingOutbox(BATCH_SIZE, now, PENDING_GRACE_MS, SENDING_STALE_MS);
        } catch (RuntimeException e) {
            log.warn("Simulation outbox claim failed: {}", e.getMessage());
            return 0;
        }
        if (claimed == null || claimed.isEmpty()) {
            return 0;
        }
        int sent = 0;
        for (OutboxRow row : claimed) {
            if (row == null || row.taskId() == null) {
                continue;
            }
            int attempt = row.attempt() + 1;
            try {
                boolean published = kafkaBridge.publishRequestPayload(
                        row.messageKey() == null ? row.taskId().toString() : row.messageKey(), row.payloadJson());
                if (published) {
                    repository.updateOutboxStatus(row.taskId(), "SENT", attempt);
                    sent++;
                } else {
                    repository.updateOutboxStatus(row.taskId(), "PENDING", attempt);
                }
            } catch (RuntimeException e) {
                log.warn("Simulation outbox republish failed for task {}: {}", row.taskId(), e.getMessage());
                try {
                    repository.updateOutboxStatus(row.taskId(), "PENDING", attempt);
                } catch (RuntimeException ignored) {
                    log.debug("Unable to reset outbox status for task {}: {}", row.taskId(), ignored.getMessage());
                }
            }
        }
        if (sent > 0) {
            log.info("Simulation outbox retry republished {} of {} claimed row(s)", sent, claimed.size());
        }
        return sent;
    }
}
