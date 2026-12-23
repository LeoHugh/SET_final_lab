package com.sconnect.simulation.service;

import com.sconnect.simulation.model.SimulationContracts.SimTaskResponseMessage;

/**
 * Outbound channel for RUNNING / terminal task events (Kafka sim.task.res in production).
 */
@FunctionalInterface
public interface TaskResponsePublisher {

    void publish(SimTaskResponseMessage message);
}
