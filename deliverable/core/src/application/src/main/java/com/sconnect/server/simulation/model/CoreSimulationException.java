// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.model;

import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorCode;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorResponse;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Domain exception carrying the frozen SIM-* error code, HTTP status, retryable flag and safe details.
 */
public class CoreSimulationException extends RuntimeException {

    private final int httpStatus;
    private final SimulationErrorCode simulationErrorCode;
    private final Map<String, Object> details;
    private final boolean retryable;

    public CoreSimulationException(SimulationErrorCode simulationErrorCode, String message, Map<String, Object> details) {
        this(simulationErrorCode, message, simulationErrorCode.retryable(), details);
    }

    public CoreSimulationException(SimulationErrorCode simulationErrorCode,
                                   String message,
                                   boolean retryable,
                                   Map<String, Object> details) {
        super(message);
        this.httpStatus = simulationErrorCode.httpStatus();
        this.simulationErrorCode = simulationErrorCode;
        this.retryable = retryable;
        this.details = immutableDetails(details);
    }

    private static Map<String, Object> immutableDetails(Map<String, Object> details) {
        if (details == null || details.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(details));
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    public SimulationErrorCode getSimulationErrorCode() {
        return simulationErrorCode;
    }

    public Map<String, Object> getDetails() {
        return details;
    }

    public boolean isRetryable() {
        return retryable;
    }

    public SimulationErrorResponse toErrorResponse(String traceId) {
        return new SimulationErrorResponse(
                httpStatus,
                getMessage(),
                simulationErrorCode.platformErrorCode(),
                System.currentTimeMillis(),
                simulationErrorCode,
                traceId,
                details);
    }

    public static CoreSimulationException badRequest(String message, String field, Object rejectedValue, String expected) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (field != null) {
            details.put("field", field);
        }
        details.put("rejectedValue", rejectedValue);
        if (expected != null) {
            details.put("expected", expected);
        }
        return new CoreSimulationException(SimulationErrorCode.INVALID_ARGUMENT, message, details);
    }

    public static CoreSimulationException invalidArgument(String message, String field, Object rejectedValue, String expected) {
        return badRequest(message, field, rejectedValue, expected);
    }

    public static CoreSimulationException invalidContingencySet(String message, String field, Object rejectedValue, String expected) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (field != null) {
            details.put("field", field);
        }
        details.put("rejectedValue", rejectedValue);
        if (expected != null) {
            details.put("expected", expected);
        }
        return new CoreSimulationException(SimulationErrorCode.INVALID_CONTINGENCY_SET, message, details);
    }

    /**
     * N-1 contingency semantic rejection carrying the offending item index and {@code contingencyId}
     * (AC-09-2 requires both to be traceable from {@code details}).
     */
    public static CoreSimulationException invalidContingencySet(String message,
                                                                String field,
                                                                Object rejectedValue,
                                                                String expected,
                                                                Integer index,
                                                                String contingencyId) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (field != null) {
            details.put("field", field);
        }
        if (index != null) {
            details.put("index", index);
        }
        if (contingencyId != null) {
            details.put("contingencyId", contingencyId);
        }
        details.put("rejectedValue", rejectedValue);
        if (expected != null) {
            details.put("expected", expected);
        }
        return new CoreSimulationException(SimulationErrorCode.INVALID_CONTINGENCY_SET, message, details);
    }

    public static CoreSimulationException invalidModelFile(String message, Object modelId) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (modelId != null) {
            details.put("modelId", modelId);
        }
        return new CoreSimulationException(SimulationErrorCode.INVALID_MODEL_FILE, message, details);
    }

    public static CoreSimulationException invalidModelFileField(String message, String field, Object rejectedValue) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (field != null) {
            details.put("field", field);
        }
        details.put("rejectedValue", rejectedValue);
        return new CoreSimulationException(SimulationErrorCode.INVALID_MODEL_FILE, message, details);
    }

    public static CoreSimulationException unsupportedModelFormat(String message, Object fileName) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("field", "file");
        details.put("rejectedValue", fileName);
        details.put("expected", ".xiidm, .cdf or .m");
        return new CoreSimulationException(SimulationErrorCode.UNSUPPORTED_MODEL_FORMAT, message, details);
    }

    public static CoreSimulationException modelFileTooLarge(String message, long sizeBytes, long maxBytes) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("field", "file");
        details.put("sizeBytes", sizeBytes);
        details.put("maxBytes", maxBytes);
        return new CoreSimulationException(SimulationErrorCode.MODEL_FILE_TOO_LARGE, message, details);
    }

    public static CoreSimulationException unauthenticated() {
        return new CoreSimulationException(SimulationErrorCode.UNAUTHENTICATED,
                "Authentication is required", Map.of());
    }

    public static CoreSimulationException forbiddenRole() {
        return new CoreSimulationException(SimulationErrorCode.ROLE_NOT_ALLOWED,
                "You don't have permission to perform this simulation operation!", Map.of());
    }

    public static CoreSimulationException forbiddenTenant() {
        return new CoreSimulationException(SimulationErrorCode.TENANT_ACCESS_DENIED,
                "Resource does not exist or you have no access to it", Map.of());
    }

    public static CoreSimulationException modelNotFound(Object modelId) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (modelId != null) {
            details.put("modelId", String.valueOf(modelId));
        }
        return new CoreSimulationException(SimulationErrorCode.MODEL_NOT_FOUND,
                "Grid model not found", details);
    }

    public static CoreSimulationException taskNotFound(Object taskId) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (taskId != null) {
            details.put("taskId", String.valueOf(taskId));
        }
        return new CoreSimulationException(SimulationErrorCode.TASK_NOT_FOUND,
                "Simulation task not found", details);
    }

    public static CoreSimulationException resultNotFound(Object taskId) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (taskId != null) {
            details.put("taskId", String.valueOf(taskId));
        }
        return new CoreSimulationException(SimulationErrorCode.RESULT_NOT_FOUND,
                "Result file is not available yet", details);
    }

    public static CoreSimulationException stateConflict(String message, Map<String, Object> details) {
        return new CoreSimulationException(SimulationErrorCode.TASK_STATE_CONFLICT, message, details);
    }

    public static CoreSimulationException featureNotAvailable(String field) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (field != null) {
            details.put("field", field);
        }
        return new CoreSimulationException(SimulationErrorCode.FEATURE_NOT_AVAILABLE,
                "This feature is not available in the current release", details);
    }

    public static CoreSimulationException internalError() {
        return new CoreSimulationException(SimulationErrorCode.INTERNAL_ERROR,
                "Unexpected internal error", Map.of());
    }

    public static CoreSimulationException internalError(String message) {
        return new CoreSimulationException(SimulationErrorCode.INTERNAL_ERROR, message, Map.of());
    }

    public static CoreSimulationException serviceUnavailable() {
        return serviceUnavailable("Simulation service is currently unavailable");
    }

    public static CoreSimulationException serviceUnavailable(String message) {
        return new CoreSimulationException(SimulationErrorCode.SERVICE_UNAVAILABLE, message, Map.of());
    }

    public static CoreSimulationException dependencyUnavailable() {
        return new CoreSimulationException(SimulationErrorCode.DEPENDENCY_UNAVAILABLE,
                "Simulation engine initialization failed", Map.of());
    }
}
