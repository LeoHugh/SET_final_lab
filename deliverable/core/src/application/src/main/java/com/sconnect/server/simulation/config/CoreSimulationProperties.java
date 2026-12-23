// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Defaults mirror {@code docs/02-requirements/contracts/simulation-flags.defaults.env}
 * (Sprint 1 / 4.4.2).
 */
@Component
@ConfigurationProperties(prefix = "simulation")
public class CoreSimulationProperties {

    // --- Sprint capability switches (contract §10.1) ---
    private boolean customModelEnabled = false;
    private boolean adjustmentsEnabled = false;
    private boolean n1Enabled = false;
    private boolean diagramEnabled = false;
    private boolean cancelEnabled = false;
    private boolean timeoutEnabled = false;
    private boolean alertStub = true;
    private boolean rateLimitEnabled = false;

    // --- Concurrency & timeout baseline (RB-13) ---
    private int maxConcurrent = 2;
    private int queueCapacity = 10;
    private int taskTimeoutSeconds = 60;

    // --- Runtime settings ---
    private String internalUrl = "http://simulation-service:28193";
    private String internalToken = "";
    private String storageDir = "/var/lib/sconnect/simulation";
    private Kafka kafka = new Kafka();

    public static class Kafka {
        private boolean enabled = true;
        private String bootstrapServers = "localhost:28154";
        private String requestTopic = "sim.task.req";
        private String responseTopic = "sim.task.res";
        private String consumerGroup = "core-simulation-result";

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getBootstrapServers() {
            return bootstrapServers;
        }

        public void setBootstrapServers(String bootstrapServers) {
            this.bootstrapServers = bootstrapServers;
        }

        public String getRequestTopic() {
            return requestTopic;
        }

        public void setRequestTopic(String requestTopic) {
            this.requestTopic = requestTopic;
        }

        public String getResponseTopic() {
            return responseTopic;
        }

        public void setResponseTopic(String responseTopic) {
            this.responseTopic = responseTopic;
        }

        public String getConsumerGroup() {
            return consumerGroup;
        }

        public void setConsumerGroup(String consumerGroup) {
            this.consumerGroup = consumerGroup;
        }
    }

    public boolean isCustomModelEnabled() {
        return customModelEnabled;
    }

    public void setCustomModelEnabled(boolean customModelEnabled) {
        this.customModelEnabled = customModelEnabled;
    }

    public boolean isAdjustmentsEnabled() {
        return adjustmentsEnabled;
    }

    public void setAdjustmentsEnabled(boolean adjustmentsEnabled) {
        this.adjustmentsEnabled = adjustmentsEnabled;
    }

    public boolean isN1Enabled() {
        return n1Enabled;
    }

    public void setN1Enabled(boolean n1Enabled) {
        this.n1Enabled = n1Enabled;
    }

    public boolean isDiagramEnabled() {
        return diagramEnabled;
    }

    public void setDiagramEnabled(boolean diagramEnabled) {
        this.diagramEnabled = diagramEnabled;
    }

    public boolean isCancelEnabled() {
        return cancelEnabled;
    }

    public void setCancelEnabled(boolean cancelEnabled) {
        this.cancelEnabled = cancelEnabled;
    }

    public boolean isTimeoutEnabled() {
        return timeoutEnabled;
    }

    public void setTimeoutEnabled(boolean timeoutEnabled) {
        this.timeoutEnabled = timeoutEnabled;
    }

    public boolean isAlertStub() {
        return alertStub;
    }

    public void setAlertStub(boolean alertStub) {
        this.alertStub = alertStub;
    }

    public boolean isRateLimitEnabled() {
        return rateLimitEnabled;
    }

    public void setRateLimitEnabled(boolean rateLimitEnabled) {
        this.rateLimitEnabled = rateLimitEnabled;
    }

    public int getMaxConcurrent() {
        return maxConcurrent;
    }

    public void setMaxConcurrent(int maxConcurrent) {
        this.maxConcurrent = maxConcurrent;
    }

    public int getQueueCapacity() {
        return queueCapacity;
    }

    public void setQueueCapacity(int queueCapacity) {
        this.queueCapacity = queueCapacity;
    }

    public int getTaskTimeoutSeconds() {
        return taskTimeoutSeconds;
    }

    public void setTaskTimeoutSeconds(int taskTimeoutSeconds) {
        this.taskTimeoutSeconds = taskTimeoutSeconds;
    }

    public String getInternalUrl() {
        return internalUrl;
    }

    public void setInternalUrl(String internalUrl) {
        this.internalUrl = internalUrl;
    }

    public String getInternalToken() {
        return internalToken;
    }

    public void setInternalToken(String internalToken) {
        this.internalToken = internalToken;
    }

    public String getStorageDir() {
        return storageDir;
    }

    public void setStorageDir(String storageDir) {
        this.storageDir = storageDir;
    }

    public Kafka getKafka() {
        return kafka;
    }

    public void setKafka(Kafka kafka) {
        this.kafka = kafka;
    }
}
