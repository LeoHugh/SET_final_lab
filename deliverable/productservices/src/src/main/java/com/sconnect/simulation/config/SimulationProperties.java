package com.sconnect.simulation.config;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Binds all {@code SC_SIM_*} capability flags, concurrency defaults and runtime settings.
 * Defaults mirror {@code docs/02-requirements/contracts/simulation-flags.defaults.env} (Sprint 2 / 4.4.3).
 */
@ConfigurationProperties(prefix = "sc.sim")
public class SimulationProperties {

    public static final int MIN_MAX_CONCURRENT = 1;
    public static final int MAX_MAX_CONCURRENT = 8;
    public static final int MIN_QUEUE_CAPACITY = 1;
    public static final int MAX_QUEUE_CAPACITY = 50;
    public static final int MIN_TASK_TIMEOUT_SECONDS = 1;
    public static final int MAX_TASK_TIMEOUT_SECONDS = 3600;

    // --- Service version ---
    private String serviceVersion = "4.4.4";

    // --- Sprint capability switches (§10.1) ---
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
    private String storageDir = "/var/lib/sconnect/simulation";
    private String internalToken = "";
    // --- Sprint 4 shared-state cluster / Redis settings (SC_SIM_CLUSTER_ENABLED) ---
    private boolean clusterEnabled = false;
    private String redisHost = "sim-redis";
    private int redisPort = 6379;
    private int redisTimeoutMs = 400;
    private Kafka kafka = new Kafka();

    public static class Kafka {
        private boolean enabled = true;
        private String requestTopic = "sim.task.req";
        private String responseTopic = "sim.task.res";

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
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
    }

    /**
     * Sprint 3 frozen startup parameter validation:
     * {@code SC_SIM_MAX_CONCURRENT} in [1, 8], {@code SC_SIM_QUEUE_CAPACITY} in [1, 50],
     * {@code SC_SIM_TASK_TIMEOUT_SECONDS} in [1, 3600].
     */
    @PostConstruct
    public void validate() {
        if (maxConcurrent < MIN_MAX_CONCURRENT || maxConcurrent > MAX_MAX_CONCURRENT) {
            throw new IllegalArgumentException(
                    "SC_SIM_MAX_CONCURRENT must be between " + MIN_MAX_CONCURRENT
                            + " and " + MAX_MAX_CONCURRENT + " but was " + maxConcurrent);
        }
        if (queueCapacity < MIN_QUEUE_CAPACITY || queueCapacity > MAX_QUEUE_CAPACITY) {
            throw new IllegalArgumentException(
                    "SC_SIM_QUEUE_CAPACITY must be between " + MIN_QUEUE_CAPACITY
                            + " and " + MAX_QUEUE_CAPACITY + " but was " + queueCapacity);
        }
        if (taskTimeoutSeconds < MIN_TASK_TIMEOUT_SECONDS || taskTimeoutSeconds > MAX_TASK_TIMEOUT_SECONDS) {
            throw new IllegalArgumentException(
                    "SC_SIM_TASK_TIMEOUT_SECONDS must be between " + MIN_TASK_TIMEOUT_SECONDS
                            + " and " + MAX_TASK_TIMEOUT_SECONDS + " but was " + taskTimeoutSeconds);
        }
    }

    public String getServiceVersion() {
        return serviceVersion;
    }

    public void setServiceVersion(String serviceVersion) {
        this.serviceVersion = serviceVersion;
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

    public String getInternalToken() {
        return internalToken;
    }

    public void setInternalToken(String internalToken) {
        this.internalToken = internalToken;
    }

    public Kafka getKafka() {
        return kafka;
    }

    public void setKafka(Kafka kafka) {
        this.kafka = kafka;
    }
}
