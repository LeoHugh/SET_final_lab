// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.sconnect.common.util.JacksonUtil;
import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.model.CoreSimulationContracts.BuiltInCaseDescriptor;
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
import java.util.List;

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

    public void assertHealthy() {
        if (!isHealthy()) {
            throw CoreSimulationException.serviceUnavailable();
        }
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
        try {
            return httpClient.send(request(path), HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw CoreSimulationException.serviceUnavailable();
        } catch (IOException | RuntimeException e) {
            log.warn("Simulation service request {} failed: {}", path, e.getMessage());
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
        String baseUrl = properties.getInternalUrl() == null ? "" : properties.getInternalUrl().trim();
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .GET();
        String token = properties.getInternalToken();
        if (token != null && !token.isEmpty()) {
            builder.header(TOKEN_HEADER, token);
        }
        return builder.build();
    }

    private static void ensureSuccess(int statusCode, String action) {
        if (statusCode >= 200 && statusCode < 300) {
            return;
        }
        log.warn("Simulation service returned HTTP {} while attempting to {}", statusCode, action);
        throw CoreSimulationException.serviceUnavailable();
    }
}
