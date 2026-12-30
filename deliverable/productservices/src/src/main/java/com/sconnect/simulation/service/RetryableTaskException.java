package com.sconnect.simulation.service;

/**
 * Retryable delivery conflict: another replica currently owns the single-execution claim for the
 * {@code taskId}. The Kafka bridge must NOT acknowledge the record so the message is redelivered
 * after the in-flight execution finishes or its bounded claim TTL expires.
 */
public class RetryableTaskException extends RuntimeException {

    public RetryableTaskException(String message) {
        super(message);
    }
}
