package com.sconnect.simulation.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sconnect.simulation.config.SimulationProperties;
import com.sconnect.simulation.model.SimulationContracts.InternalSimulationErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.UUID;

/**
 * Guards {@code /internal/simulation/v1/**} with the deployment-injected {@code X-Internal-Token}.
 */
@Component
public class InternalTokenFilter extends OncePerRequestFilter {

    public static final String INTERNAL_PREFIX = "/internal/simulation/v1";
    public static final String TOKEN_HEADER = "X-Internal-Token";
    public static final String TRACE_HEADER = "X-Trace-Id";

    private final SimulationProperties properties;
    private final ObjectMapper objectMapper;

    public InternalTokenFilter(SimulationProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(INTERNAL_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String provided = request.getHeader(TOKEN_HEADER);
        String expected = properties.getInternalToken();
        if (expected == null || expected.isBlank() || !tokenMatches(expected, provided)) {
            String traceId = traceId(request);
            InternalSimulationErrorResponse body = new InternalSimulationErrorResponse(
                    "SIM-401-001",
                    "Missing or invalid internal token",
                    traceId,
                    false,
                    Map.of());
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json");
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write(objectMapper.writeValueAsString(body));
            return;
        }
        filterChain.doFilter(request, response);
    }

    private static boolean tokenMatches(String expected, String provided) {
        if (provided == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8));
    }

    private static String traceId(HttpServletRequest request) {
        String traceId = request.getHeader(TRACE_HEADER);
        return traceId == null || traceId.isBlank() ? UUID.randomUUID().toString() : traceId;
    }
}
