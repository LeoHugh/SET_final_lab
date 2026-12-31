// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.config;

import com.sconnect.server.queue.util.ScCoreComponent;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Defaults mirror {@code docs/02-requirements/contracts/simulation-flags.defaults.env}
 * (Sprint 1 / 4.4.2).
 */
@ScCoreComponent
@Component
@ConfigurationProperties(prefix = "simulation")
public class CoreSimulationProperties {

    public static final int MIN_MAX_CONCURRENT = 1;
    public static final int MAX_MAX_CONCURRENT = 8;
    public static final int MIN_QUEUE_CAPACITY = 1;
    public static final int MAX_QUEUE_CAPACITY = 50;
    public static final int MIN_TASK_TIMEOUT_SECONDS = 1;
    public static final int MAX_TASK_TIMEOUT_SECONDS = 3600;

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
    private String internalUrls = "";
    private String internalToken = "";
    private String storageDir = "/var/lib/sconnect/simulation";
    // --- Sprint 4 shared-state cluster / Redis settings (SC_SIM_CLUSTER_ENABLED) ---
    private boolean clusterEnabled = false;
    private String redisHost = "sim-redis";
    private int redisPort = 6379;
    private int redisTimeoutMs = 400;
    private Kafka kafka = new Kafka();

    /**
     * Sprint 3 frozen startup validation:
     * {@code maxConcurrent} in [1, 8], {@code queueCapacity} in [1, 50],
     * {@code taskTimeoutSeconds} in [1, 3600].
     */
    @PostConstruct
    public void validate() {
        if (maxConcurrent < MIN_MAX_CONCURRENT || maxConcurrent > MAX_MAX_CONCURRENT) {
            throw new IllegalArgumentException("simulation.max-concurrent must be within ["
                    + MIN_MAX_CONCURRENT + ", " + MAX_MAX_CONCURRENT + "], got " + maxConcurrent);
        }
        if (queueCapacity < MIN_QUEUE_CAPACITY || queueCapacity > MAX_QUEUE_CAPACITY) {
            throw new IllegalArgumentException("simulation.queue-capacity must be within ["
                    + MIN_QUEUE_CAPACITY + ", " + MAX_QUEUE_CAPACITY + "], got " + queueCapacity);
        }
        if (taskTimeoutSeconds < MIN_TASK_TIMEOUT_SECONDS || taskTimeoutSeconds > MAX_TASK_TIMEOUT_SECONDS) {
            throw new IllegalArgumentException("simulation.task-timeout-seconds must be within ["
                    + MIN_TASK_TIMEOUT_SECONDS + ", " + MAX_TASK_TIMEOUT_SECONDS + "], got "
                    + taskTimeoutSeconds);
        }
    }

    public String getInternalUrls() {
        return internalUrls;
    }

    public void setInternalUrls(String internalUrls) {
        this.internalUrls = internalUrls;
    }

    public java.util.List<String> resolvedInternalUrls() {
        java.util.List<String> urls = new java.util.ArrayList<>();
        if (internalUrls != null && !internalUrls.isBlank()) {
            for (String part : internalUrls.split(",")) {
                String trimmed = part.trim();
                while (trimmed.endsWith("/")) {
                    trimmed = trimmed.substring(0, trimmed.length() - 1);
                }
                if (!trimmed.isEmpty() && !urls.contains(trimmed)) {
                    urls.add(trimmed);
                }
            }
        }
        if (urls.isEmpty() && internalUrl != null && !internalUrl.isBlank()) {
            String trimmed = internalUrl.trim();
            while (trimmed.endsWith("/")) {
                trimmed = trimmed.substring(0, trimmed.length() - 1);
            }
            if (!trimmed.isEmpty()) {
                urls.add(trimmed);
            }
        }
        return java.util.List.copyOf(urls);
    }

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

    public boolean isClusterEnabled() {
        return clusterEnabled;
    }

    public void setClusterEnabled(boolean clusterEnabled) {
        this.clusterEnabled = clusterEnabled;
    }

    public String getRedisHost() {
        return redisHost;
    }

    public void setRedisHost(String redisHost) {
        this.redisHost = redisHost;
    }

    public int getRedisPort() {
        return redisPort;
    }

    public void setRedisPort(int redisPort) {
        this.redisPort = redisPort;
    }

    public int getRedisTimeoutMs() {
        return redisTimeoutMs;
    }

    public void setRedisTimeoutMs(int redisTimeoutMs) {
        this.redisTimeoutMs = redisTimeoutMs;
    }

    public Kafka getKafka() {
        return kafka;
    }

    public void setKafka(Kafka kafka) {
        this.kafka = kafka;
    }
}
