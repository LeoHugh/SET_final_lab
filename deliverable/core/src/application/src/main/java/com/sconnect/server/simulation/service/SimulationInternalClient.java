// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.sconnect.common.util.JacksonUtil;
import com.sconnect.server.simulation.config.CoreSimulationProperties;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Internal-only HTTP client for simulation-service ({@code /internal/simulation/v1/**}).
 * Every call carries {@code X-Internal-Token}; transport errors, timeouts, non-2xx responses
 * and unhealthy actuator states surface as {@code 503 SIM-503-001}, unknown built-in cases as
 * {@code 404 SIM-404-001}.
 */
@Service
public class SimulationInternalClient {

    public static final String TOKEN_HEADER = "X-Internal-Token";
    public static final String TRACE_HEADER = "X-Trace-Id";

    private static final String INTERNAL_PREFIX = "/internal/simulation/v1";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);
    private static final Logger log = LoggerFactory.getLogger(SimulationInternalClient.class);

    private final CoreSimulationProperties properties;
    private final HttpClient httpClient;
    private final Map<String, ElementSummary> elementSummaryCache = new ConcurrentHashMap<>();

    @Autowired
    public SimulationInternalClient(CoreSimulationProperties properties) {
        this(properties, HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
    }

    SimulationInternalClient(CoreSimulationProperties properties, HttpClient httpClient) {
        this.properties = properties;
        this.httpClient = httpClient;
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
     * PBI-12 / AC-12-5: best-effort cooperative cancel on simulation-service
     * ({@code POST /internal/simulation/v1/tasks/{taskId}/cancel} with {@code X-Internal-Token}).
     */
    public void cancelTask(UUID taskId) {
        if (taskId == null) {
            throw CoreSimulationException.badRequest("taskId is required", "taskId", null, "UUID");
        }
        HttpResponse<String> response = sendString(INTERNAL_PREFIX + "/tasks/" + taskId + "/cancel", "POST", null);
        int statusCode = response.statusCode();
        if (statusCode >= 200 && statusCode < 300) {
            return;
        }
        log.warn("Simulation service returned HTTP {} while cancelling task {}", statusCode, taskId);
        throw CoreSimulationException.serviceUnavailable();
    }

    public void assertHealthy() {
        if (!isHealthy()) {
            throw CoreSimulationException.serviceUnavailable();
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
        try {
            HttpResponse<String> response = sendString("/actuator/health");
            if (response.statusCode() != 200) {
                return false;
            }
            JsonNode body = JacksonUtil.toJsonNode(response.body());
            return body != null && "UP".equalsIgnoreCase(body.path("status").asText());
        } catch (RuntimeException e) {
            log.warn("Simulation service health probe failed: {}", e.getMessage());
            return false;
        }
    }

    private HttpResponse<String> sendString(String path) {
        return sendString(request(path));
    }

    private HttpResponse<String> sendString(String path, String method, String payload) {
        return sendString(request(path, method, payload));
    }

    private HttpResponse<String> sendString(HttpRequest request) {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw CoreSimulationException.serviceUnavailable();
        } catch (IOException | RuntimeException e) {
            log.warn("Simulation service request {} failed: {}", request.uri(), e.getMessage());
            throw CoreSimulationException.serviceUnavailable();
        }
    }

    private HttpResponse<byte[]> sendBytes(String path) {
        try {
            return httpClient.send(request(path), HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw CoreSimulationException.serviceUnavailable();
        } catch (IOException | RuntimeException e) {
            log.warn("Simulation service request {} failed: {}", path, e.getMessage());
            throw CoreSimulationException.serviceUnavailable();
        }
    }

    private HttpRequest request(String path) {
        return requestBuilder(path).GET().build();
    }

    private HttpRequest request(String path, String method, String payload) {
        HttpRequest.Builder builder = requestBuilder(path)
                .header("Content-Type", "application/json");
        HttpRequest.BodyPublisher publisher = payload == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(payload);
        return builder.method(method, publisher).build();
    }

    private HttpRequest.Builder requestBuilder(String path) {
        String baseUrl = properties.getInternalUrl() == null ? "" : properties.getInternalUrl().trim();
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json");
        String token = properties.getInternalToken();
        if (token != null && !token.isEmpty()) {
            builder.header(TOKEN_HEADER, token);
        }
        return builder;
    }

    private static void ensureSuccess(int statusCode, String action) {
        if (statusCode >= 200 && statusCode < 300) {
            return;
        }
        log.warn("Simulation service returned HTTP {} while attempting to {}", statusCode, action);
        throw CoreSimulationException.serviceUnavailable();
    }
}
