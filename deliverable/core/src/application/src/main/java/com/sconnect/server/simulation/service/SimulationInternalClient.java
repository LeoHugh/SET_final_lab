// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.queue.util.ScCoreComponent;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.sconnect.common.util.JacksonUtil;
import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.config.SimulationReplicaDiscovery;
import com.sconnect.server.simulation.model.CoreSimulationContracts.BuiltInCaseDescriptor;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ElementSummary;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ModelValidationResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorCode;
import com.sconnect.server.simulation.model.CoreSimulationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Internal-only HTTP client for simulation-service ({@code /internal/simulation/v1/**}).
 * Every call carries {@code X-Internal-Token}; transport errors, timeouts, non-2xx responses
 * and unhealthy actuator states surface as {@code 503 SIM-503-001}, unknown built-in cases as
 * {@code 404 SIM-404-001}.
 *
 * <p>Sprint 4 (4.4.5) PBI-20: replica URLs are resolved dynamically from Docker DNS when
 * {@code SC_SIM_CLUSTER_ENABLED=true} (see {@link SimulationReplicaDiscovery}). Calls are spread
 * round-robin across the currently discovered replicas, fail over to the next replica on transport
 * errors / HTTP 5xx within a bounded retry budget ({@code <= 2s}), never replay against the same
 * replica and never swallow valid 4xx responses. Health checks and metrics scrape every currently
 * discovered replica individually instead of sampling the first URL.</p>
 */
@ScCoreComponent
@Service
public class SimulationInternalClient {

    public static final String TOKEN_HEADER = "X-Internal-Token";
    public static final String TRACE_HEADER = "X-Trace-Id";

    private static final String INTERNAL_PREFIX = "/internal/simulation/v1";
    private static final Duration CONNECT_TIMEOUT = Duration.ofMillis(1200);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration PROBE_TIMEOUT = Duration.ofMillis(1500);
    private static final Duration HEALTH_PROBE_BUDGET = Duration.ofMillis(1500);
    private static final Duration PER_REPLICA_HEALTH_TIMEOUT = Duration.ofMillis(450);
    private static final Duration FAILOVER_BUDGET = Duration.ofMillis(1900);
    private static final Logger log = LoggerFactory.getLogger(SimulationInternalClient.class);

    public record ReplicaMetricsSnapshot(
            String replicaId,
            String baseUrl,
            String status,
            String kluStatus,
            Integer activeThreads,
            Integer queuedTasks,
            Long heapUsedBytes,
            Long heapMaxBytes,
            String sampledAt) {
    }

    private final CoreSimulationProperties properties;
    private final SimulationReplicaDiscovery discovery;
    private final HttpClient httpClient;
    private final Map<String, ElementSummary> elementSummaryCache = new ConcurrentHashMap<>();
    private final AtomicInteger roundRobin = new AtomicInteger(0);

    @Autowired
    public SimulationInternalClient(CoreSimulationProperties properties) {
        this(properties, new SimulationReplicaDiscovery(), HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
    }

    SimulationInternalClient(CoreSimulationProperties properties, HttpClient httpClient) {
        this(properties, new SimulationReplicaDiscovery(), httpClient);
    }

    public SimulationInternalClient(CoreSimulationProperties properties,
                                    SimulationReplicaDiscovery discovery,
                                    HttpClient httpClient) {
        this.properties = properties;
        this.discovery = discovery == null ? new SimulationReplicaDiscovery() : discovery;
        this.httpClient = httpClient;
    }

    public boolean isClusterMode() {
        return discovery.isClusterEnabled();
    }

    public List<BuiltInCaseDescriptor> listBuiltIn() {
        HttpResponse<String> response = sendString(INTERNAL_PREFIX + "/built-in");
        ensureSuccess(response.statusCode(), "list built-in cases");
        try {
            List<BuiltInCaseDescriptor> cases = JacksonUtil.fromString(response.body(),
                    new TypeReference<List<BuiltInCaseDescriptor>>() {
                    });
            return cases == null ? List.of() : cases;
        } catch (RuntimeException e) {
            log.warn("Invalid built-in case response from simulation-service: {}", e.getMessage());
            throw CoreSimulationException.serviceUnavailable("Simulation service returned an invalid built-in case list");
        }
    }

    public byte[] fetchBuiltInXiidm(String caseCode) {
        if (caseCode == null || caseCode.isBlank()) {
            throw CoreSimulationException.modelNotFound(caseCode);
        }
        HttpResponse<byte[]> response = sendBytes(INTERNAL_PREFIX + "/built-in/" + caseCode + "/xiidm");
        if (response.statusCode() == 404) {
            throw CoreSimulationException.modelNotFound(caseCode);
        }
        ensureSuccess(response.statusCode(), "fetch built-in case " + caseCode);
        return response.body() == null ? new byte[0] : response.body();
    }

    /**
     * PBI-12 / PBI-15 / AC-15-7: broadcasts cooperative cancel to all currently discovered
     * simulation-service replicas so the replica holding a RUNNING task interrupts it while others
     * record a tombstone.
     */
    public void cancelTask(UUID taskId) {
        if (taskId == null) {
            throw CoreSimulationException.badRequest("taskId is required", "taskId", null, "UUID");
        }
        List<String> urls = discoveredReplicaUrls();
        boolean anySucceeded = false;
        for (String baseUrl : urls) {
            try {
                HttpResponse<String> response = sendStringTo(baseUrl, INTERNAL_PREFIX + "/tasks/" + taskId + "/cancel",
                        "POST", null, REQUEST_TIMEOUT);
                int statusCode = response.statusCode();
                if (statusCode >= 200 && statusCode < 300) {
                    anySucceeded = true;
                } else {
                    log.warn("Simulation replica {} returned HTTP {} while cancelling task {}", baseUrl, statusCode, taskId);
                }
            } catch (RuntimeException e) {
                log.warn("Simulation replica {} unreachable while cancelling task {}: {}", baseUrl, taskId, e.getMessage());
            }
        }
        if (!anySucceeded) {
            throw CoreSimulationException.serviceUnavailable();
        }
    }

    public void assertHealthy() {
        if (!isHealthy()) {
            throw CoreSimulationException.serviceUnavailable();
        }
    }

    public int healthyReplicaCount() {
        long budgetDeadline = System.nanoTime() + HEALTH_PROBE_BUDGET.toNanos();
        List<String> urls = discoveredReplicaUrls();
        if (urls.isEmpty()) {
            return 0;
        }
        int healthy = 0;
        for (String baseUrl : urls) {
            long remainingNanos = budgetDeadline - System.nanoTime();
            if (remainingNanos <= 0) {
                break;
            }
            long remainingMs = Math.max(1, remainingNanos / 1_000_000);
            Duration timeout = Duration.ofMillis(
                    Math.min(PER_REPLICA_HEALTH_TIMEOUT.toMillis(), remainingMs));
            if (isReplicaHealthy(baseUrl, timeout)) {
                healthy++;
            }
        }
        return healthy;
    }

    public List<ReplicaMetricsSnapshot> scrapeReplicaMetrics() {
        List<String> urls = discoveredReplicaUrls();
        List<ReplicaMetricsSnapshot> snapshots = new ArrayList<>(urls.size());
        for (int i = 0; i < urls.size(); i++) {
            String baseUrl = urls.get(i);
            String replicaId = deriveReplicaId(baseUrl, i + 1);
            String now = java.time.Instant.now().toString();
            String status = "DOWN";
            String kluStatus = "DOWN";
            try {
                HttpResponse<String> healthResp = sendStringTo(baseUrl, "/actuator/health", "GET", null, PROBE_TIMEOUT);
                if (healthResp.statusCode() == 200) {
                    JsonNode body = JacksonUtil.toJsonNode(healthResp.body());
                    if (body != null && "UP".equalsIgnoreCase(body.path("status").asText())) {
                        status = "UP";
                        kluStatus = body.path("components").path("klu").path("status").asText("UP");
                    }
                }
            } catch (RuntimeException e) {
                log.debug("Health probe failed for {}: {}", replicaId, e.getMessage());
            }
            Integer activeThreads = null;
            Integer queuedTasks = null;
            Long heapUsed = null;
            Long heapMax = null;
            if ("UP".equals(status)) {
                try {
                    HttpResponse<String> promResp = sendStringTo(baseUrl, "/actuator/prometheus", "GET", null, PROBE_TIMEOUT);
                    if (promResp.statusCode() == 200 && promResp.body() != null) {
                        String prom = promResp.body();
                        activeThreads = parsePrometheusInt(prom, "executor_active_threads", "simulation-solver");
                        queuedTasks = parsePrometheusInt(prom, "executor_queued_tasks", "simulation-solver");
                        heapUsed = sumPrometheusMetric(prom, "jvm_memory_used_bytes", "area=\"heap\"");
                        heapMax = sumPrometheusMetric(prom, "jvm_memory_max_bytes", "area=\"heap\"");
                    }
                } catch (RuntimeException e) {
                    log.debug("Prometheus scrape failed for {}: {}", replicaId, e.getMessage());
                }
            }
            snapshots.add(new ReplicaMetricsSnapshot(
                    replicaId, baseUrl, status, kluStatus, activeThreads, queuedTasks, heapUsed, heapMax, now));
        }
        return List.copyOf(snapshots);
    }

    private boolean isReplicaHealthy(String baseUrl, Duration timeout) {
        try {
            HttpResponse<String> response = sendStringTo(baseUrl, "/actuator/health", "GET", null, timeout);
            if (response.statusCode() != 200) {
                return false;
            }
            JsonNode body = JacksonUtil.toJsonNode(response.body());
            return body != null && "UP".equalsIgnoreCase(body.path("status").asText());
        } catch (RuntimeException e) {
            log.warn("Simulation service health probe {} failed: {}", baseUrl, e.getMessage());
            return false;
        }
    }

    /**
     * Current replica URLs in discovery order (no round-robin rotation). Used for health checks,
     * metrics and cancel broadcast so every discovered replica is reported.
     */
    public List<String> discoveredReplicaUrls() {
        List<String> urls = discovery.resolveUrls(properties);
        return urls == null ? List.of() : urls;
    }

    /**
     * Load-balanced replica URLs: a rotated view of {@link #discoveredReplicaUrls()} starting at the
     * next round-robin replica. Empty in cluster mode when DNS currently yields no instance (never
     * falls back to the static URL); legacy static resolution is preserved when cluster mode is off.
     */
    public List<String> replicaUrls() {
        List<String> urls = discoveredReplicaUrls();
        if (urls.size() <= 1) {
            return urls;
        }
        int start = Math.floorMod(roundRobin.getAndIncrement(), urls.size());
        List<String> rotated = new ArrayList<>(urls.size());
        for (int i = 0; i < urls.size(); i++) {
            rotated.add(urls.get((start + i) % urls.size()));
        }
        return List.copyOf(rotated);
    }

    private static String deriveReplicaId(String baseUrl, int index) {
        try {
            URI uri = URI.create(baseUrl);
            String host = uri.getHost();
            if (host != null && !host.isBlank()) {
                int port = uri.getPort();
                if (port > 0 && port != 28193) {
                    return host + ":" + port;
                }
                return host;
            }
        } catch (RuntimeException ignored) {
        }
        return "simulation-service-" + index;
    }

    private static Integer parsePrometheusInt(String prom, String metricName, String labelHint) {
        Double val = null;
        for (String line : prom.split("\\R")) {
            if (line.isEmpty() || line.startsWith("#") || !line.startsWith(metricName)) {
                continue;
            }
            if (labelHint != null && !line.contains(labelHint)) {
                continue;
            }
            Double parsed = parsePromValue(line);
            if (parsed != null) {
                val = parsed;
                break;
            }
        }
        return val == null ? 0 : (int) Math.round(val);
    }

    private static Long sumPrometheusMetric(String prom, String metricName, String labelContains) {
        double sum = 0.0;
        boolean found = false;
        for (String line : prom.split("\\R")) {
            if (line.isEmpty() || line.startsWith("#") || !line.startsWith(metricName)) {
                continue;
            }
            if (labelContains != null && !line.contains(labelContains)) {
                continue;
            }
            Double parsed = parsePromValue(line);
            if (parsed != null && parsed >= 0) {
                sum += parsed;
                found = true;
            }
        }
        return found ? Math.round(sum) : null;
    }

    private static Double parsePromValue(String line) {
        int lastSpace = line.lastIndexOf(' ');
        if (lastSpace < 0 || lastSpace >= line.length() - 1) {
            return null;
        }
        try {
            double v = Double.parseDouble(line.substring(lastSpace + 1).trim());
            return Double.isFinite(v) ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public ModelValidationResponse validateModel(String format, String objectKey, String sha256) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("format", format);
        payload.put("objectKey", objectKey);
        payload.put("sha256", sha256);
        String body = JacksonUtil.writeValueAsString(payload);
        HttpResponse<String> response = sendString(INTERNAL_PREFIX + "/models/validate", "POST", body);
        int statusCode = response.statusCode();
        if (statusCode == 400) {
            throw new CoreSimulationException(SimulationErrorCode.INVALID_MODEL_FILE,
                    "Uploaded grid model failed validation", Map.of());
        }
        if (statusCode < 200 || statusCode >= 300) {
            log.warn("Simulation service returned HTTP {} while validating model {}", statusCode, objectKey);
            throw CoreSimulationException.serviceUnavailable();
        }
        try {
            ModelValidationResponse parsed = JacksonUtil.fromString(response.body(), ModelValidationResponse.class);
            if (parsed == null) {
                throw CoreSimulationException.serviceUnavailable();
            }
            return parsed;
        } catch (CoreSimulationException e) {
            throw e;
        } catch (RuntimeException e) {
            log.warn("Invalid model validation response from simulation-service: {}", e.getMessage());
            throw CoreSimulationException.serviceUnavailable("Simulation service returned an invalid model validation response");
        }
    }

    public void cacheElementSummary(UUID modelId, String sha256, ElementSummary elementSummary) {
        if (modelId == null || sha256 == null || sha256.isBlank() || elementSummary == null) {
            return;
        }
        elementSummaryCache.put(cacheKey(modelId, sha256), elementSummary);
    }

    public ElementSummary cachedElementSummary(UUID modelId, String sha256) {
        if (modelId == null || sha256 == null || sha256.isBlank()) {
            return null;
        }
        return elementSummaryCache.get(cacheKey(modelId, sha256));
    }

    private static String cacheKey(UUID modelId, String sha256) {
        return modelId + ":" + sha256;
    }

    public boolean isHealthy() {
        return healthyReplicaCount() > 0;
    }

    private HttpResponse<String> sendString(String path) {
        return sendString(path, "GET", null);
    }

    private HttpResponse<String> sendString(String path, String method, String payload) {
        List<String> urls = replicaUrls();
        if (urls.isEmpty()) {
            throw CoreSimulationException.serviceUnavailable();
        }
        long budgetDeadline = System.nanoTime() + FAILOVER_BUDGET.toNanos();
        CoreSimulationException lastFailure = null;
        for (int i = 0; i < urls.size(); i++) {
            String baseUrl = urls.get(i);
            Duration timeout = attemptTimeout(i, budgetDeadline);
            if (timeout == null) {
                break;
            }
            try {
                HttpResponse<String> response = sendStringTo(baseUrl, path, method, payload, timeout);
                if (response.statusCode() >= 500 && i < urls.size() - 1) {
                    log.warn("Simulation replica {} returned HTTP {} for {}; failing over", baseUrl,
                            response.statusCode(), path);
                    lastFailure = CoreSimulationException.serviceUnavailable();
                    continue;
                }
                return response;
            } catch (CoreSimulationException e) {
                lastFailure = e;
            }
        }
        throw lastFailure != null ? lastFailure : CoreSimulationException.serviceUnavailable();
    }

    private Duration attemptTimeout(int attempt, long budgetDeadlineNanos) {
        if (attempt == 0) {
            return REQUEST_TIMEOUT;
        }
        long remainingNanos = budgetDeadlineNanos - System.nanoTime();
        if (remainingNanos <= 0) {
            return null;
        }
        long remainingMs = Math.max(1, remainingNanos / 1_000_000);
        return Duration.ofMillis(Math.min(REQUEST_TIMEOUT.toMillis(), remainingMs));
    }

    private HttpResponse<String> sendStringTo(String baseUrl, String path, String method, String payload, Duration timeout) {
        HttpRequest req = requestFor(baseUrl, path, method, payload, timeout);
        try {
            return httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw CoreSimulationException.serviceUnavailable();
        } catch (IOException | RuntimeException e) {
            log.warn("Simulation service request {} failed: {}", req.uri(), e.getMessage());
            throw CoreSimulationException.serviceUnavailable();
        }
    }

    private HttpResponse<byte[]> sendBytes(String path) {
        List<String> urls = replicaUrls();
        if (urls.isEmpty()) {
            throw CoreSimulationException.serviceUnavailable();
        }
        long budgetDeadline = System.nanoTime() + FAILOVER_BUDGET.toNanos();
        CoreSimulationException lastFailure = null;
        for (int i = 0; i < urls.size(); i++) {
            String baseUrl = urls.get(i);
            Duration timeout = attemptTimeout(i, budgetDeadline);
            if (timeout == null) {
                break;
            }
            HttpRequest req = requestFor(baseUrl, path, "GET", null, timeout);
            try {
                HttpResponse<byte[]> response = httpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());
                if (response.statusCode() >= 500 && i < urls.size() - 1) {
                    log.warn("Simulation replica {} returned HTTP {} for {}; failing over", baseUrl,
                            response.statusCode(), path);
                    lastFailure = CoreSimulationException.serviceUnavailable();
                    continue;
                }
                return response;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw CoreSimulationException.serviceUnavailable();
            } catch (IOException | RuntimeException e) {
                log.warn("Simulation service request {} failed: {}", req.uri(), e.getMessage());
                lastFailure = CoreSimulationException.serviceUnavailable();
            }
        }
        throw lastFailure != null ? lastFailure : CoreSimulationException.serviceUnavailable();
    }

    private HttpRequest requestFor(String baseUrl, String path, String method, String payload, Duration timeout) {
        String cleanBase = baseUrl == null ? "" : baseUrl.trim();
        while (cleanBase.endsWith("/")) {
            cleanBase = cleanBase.substring(0, cleanBase.length() - 1);
        }
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(cleanBase + path))
                .timeout(timeout)
                .header("Accept", path.contains("prometheus") ? "text/plain" : "application/json");
        String token = properties.getInternalToken();
        if (token != null && !token.isEmpty()) {
            builder.header(TOKEN_HEADER, token);
        }
        if ("GET".equalsIgnoreCase(method)) {
            return builder.GET().build();
        }
        builder.header("Content-Type", "application/json");
        HttpRequest.BodyPublisher publisher = payload == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(payload);
        return builder.method(method, publisher).build();
    }

    private static void ensureSuccess(int statusCode, String action) {
        if (statusCode >= 200 && statusCode < 300) {
            return;
        }
        log.warn("Simulation service returned HTTP {} while attempting to {}", statusCode, action);
        throw CoreSimulationException.serviceUnavailable();
    }
}
