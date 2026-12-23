package com.sconnect.simulation.model;

import java.util.Map;

/**
 * Domain exception carrying a frozen SIM-xxx error code, retryable flag, machine reason and safe details.
 */
public class SimulationException extends RuntimeException {

    private final String code;
    private final boolean retryable;
    private final String reason;
    private final Map<String, Object> details;

    public SimulationException(String code, String message, boolean retryable, String reason, Map<String, Object> details) {
        super(message);
        this.code = code;
        this.retryable = retryable;
        this.reason = reason;
        this.details = details == null ? Map.of() : Map.copyOf(details);
    }

    public String getCode() {
        return code;
    }

    public boolean isRetryable() {
        return retryable;
    }

    public String getReason() {
        return reason;
    }

    public Map<String, Object> getDetails() {
        return details;
    }

    /**
     * HTTP status derived from the frozen code (SIM-XXX-NNN -> XXX).
     */
    public int httpStatus() {
        String[] parts = code.split("-");
        if (parts.length >= 2) {
            try {
                return Integer.parseInt(parts[1]);
            } catch (NumberFormatException ignored) {
                // fall through to 500
            }
        }
        return 500;
    }

    public SimulationContracts.SimulationErrorPayload toPayload() {
        return new SimulationContracts.SimulationErrorPayload(code, getMessage(), retryable, reason, details);
    }

    public SimulationContracts.InternalSimulationErrorResponse toInternalResponse(String traceId) {
        return new SimulationContracts.InternalSimulationErrorResponse(code, getMessage(), traceId, retryable, details);
    }
}
