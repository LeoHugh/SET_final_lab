// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/**
 * Frozen v1.0 DTOs and enums of openapi-simulation.v1.json and asyncapi-simulation.v1.json.
 * Field names are aligned byte-for-byte with the published contracts.
 */
public final class CoreSimulationContracts {

    private CoreSimulationContracts() {
    }

    public static final String SCHEMA_VERSION = "1.0";

    // --- enums (serialized by name unless explicitly annotated) ---

    public enum SimulationTaskStatus {
        PENDING, RUNNING, SUCCEEDED, FAILED, TIMEOUT, CANCELLED
    }

    public enum SimulationTaskType {
        LOAD_FLOW, N1_SECURITY_ANALYSIS
    }

    public enum LoadFlowMode {
        AC, DC
    }

    public enum ModelSourceType {
        BUILT_IN, UPLOAD
    }

    public enum ModelFormat {
        XIIDM, IEEE_CDF, MATPOWER
    }

    public enum BuiltInCase {
        IEEE_14, IEEE_30, IEEE_118
    }

    public enum ContingencyElementType {
        BRANCH, TRANSFORMER
    }

    public enum ContingencyResultStatus {
        CONVERGED, NON_CONVERGED, ISLANDED, SKIPPED
    }

    public enum ViolationType {
        BUS_UNDER_VOLTAGE, BUS_OVER_VOLTAGE, BRANCH_OVERLOAD
    }

    public enum ViolationSeverity {
        CRITICAL, MAJOR, MINOR, WARNING, INDETERMINATE
    }

    public enum DiagramType {
        SLD, NAD
    }

    public enum AdjustmentElementType {
        LOAD, GENERATOR
    }

    /**
     * 19 frozen SIM-* codes with their HTTP status, platform errorCode and retryability.
     */
    public enum SimulationErrorCode {
        INVALID_ARGUMENT("SIM-400-001", 400, 30, false),
        UNSUPPORTED_MODEL_FORMAT("SIM-400-002", 400, 30, false),
        INVALID_MODEL_FILE("SIM-400-003", 400, 30, false),
        MODEL_FILE_TOO_LARGE("SIM-400-004", 400, 30, false),
        INVALID_CONTINGENCY_SET("SIM-400-005", 400, 30, false),
        UNAUTHENTICATED("SIM-401-001", 401, 10, false),
        ROLE_NOT_ALLOWED("SIM-403-001", 403, 20, false),
        TENANT_ACCESS_DENIED("SIM-403-002", 403, 20, false),
        MODEL_NOT_FOUND("SIM-404-001", 404, 32, false),
        TASK_NOT_FOUND("SIM-404-002", 404, 32, false),
        RESULT_NOT_FOUND("SIM-404-003", 404, 32, false),
        TASK_TIMEOUT("SIM-408-001", 504, 2, false),
        TASK_STATE_CONFLICT("SIM-409-001", 409, 35, false),
        LOAD_FLOW_NOT_CONVERGED("SIM-422-001", 422, 30, false),
        CAPACITY_EXCEEDED("SIM-429-001", 429, 33, true),
        INTERNAL_ERROR("SIM-500-001", 500, 2, true),
        FEATURE_NOT_AVAILABLE("SIM-501-001", 501, 2, false),
        SERVICE_UNAVAILABLE("SIM-503-001", 503, 2, true),
        DEPENDENCY_UNAVAILABLE("SIM-503-002", 503, 2, true);

        private final String code;
        private final int httpStatus;
        private final int platformErrorCode;
        private final boolean retryable;

        SimulationErrorCode(String code, int httpStatus, int platformErrorCode, boolean retryable) {
            this.code = code;
            this.httpStatus = httpStatus;
            this.platformErrorCode = platformErrorCode;
            this.retryable = retryable;
        }

        @JsonValue
        public String getCode() {
            return code;
        }

        public int httpStatus() {
            return httpStatus;
        }

        public int platformErrorCode() {
            return platformErrorCode;
        }

        public boolean retryable() {
            return retryable;
        }

        @JsonCreator
        public static SimulationErrorCode fromCode(String value) {
            if (value == null) {
                return null;
            }
            for (SimulationErrorCode code : values()) {
                if (code.code.equals(value) || code.name().equals(value)) {
                    return code;
                }
            }
            return null;
        }
    }

    // --- REST DTOs ---

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BuiltInCaseDescriptor(
            BuiltInCase caseCode,
            String name,
            ModelFormat format,
            int busCount,
            int branchCount,
            int generatorCount,
            String sha256,
            long sizeBytes) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Features(
            boolean customModelUpload,
            boolean loadFlow,
            boolean n1SecurityAnalysis,
            boolean diagram,
            boolean cancel) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ElementSummary(
            List<String> loadIds,
            List<String> generatorIds,
            List<String> branchIds,
            List<String> transformerIds) {

        public ElementSummary {
            loadIds = loadIds == null ? List.of() : List.copyOf(loadIds);
            generatorIds = generatorIds == null ? List.of() : List.copyOf(generatorIds);
            branchIds = branchIds == null ? List.of() : List.copyOf(branchIds);
            transformerIds = transformerIds == null ? List.of() : List.copyOf(transformerIds);
        }

        public boolean contains(AdjustmentElementType elementType, String elementId) {
            if (elementType == null || elementId == null) {
                return false;
            }
            return switch (elementType) {
                case LOAD -> loadIds.contains(elementId);
                case GENERATOR -> generatorIds.contains(elementId);
            };
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ModelValidationResponse(
            int busCount,
            int branchCount,
            int generatorCount,
            ElementSummary elementSummary) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record EngineInfo(
            String serviceVersion,
            String powsyblVersion,
            String solverName,
            String solverVersion,
            String jvmVersion,
            List<String> supportedTaskTypes,
            List<String> supportedFormats,
            Features features) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record EngineMetadata(
            String powsyblVersion,
            String solverName,
            String solverVersion,
            String jvmVersion) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record VoltageLimits(
            Double minPu,
            Double maxPu) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ElementAdjustment(
            String elementType,
            String elementId,
            Double targetPMw,
            Double targetQMvar) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ContingencySpec(
            String contingencyId,
            String elementId,
            String elementType) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SimulationTaskCreateRequest(
            String name,
            String taskType,
            String modelId,
            JsonNode parameters) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LoadFlowParameters(
            String mode,
            Double tolerance,
            Integer maxIterations,
            Double loadScale,
            String slackBusId,
            VoltageLimits voltageLimits,
            Double branchLoadingLimitPercent,
            Boolean generateDiagram,
            DiagramType diagramType,
            List<ElementAdjustment> adjustments) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record N1SecurityAnalysisParameters(
            String mode,
            Double tolerance,
            Integer maxIterations,
            Double loadScale,
            String slackBusId,
            VoltageLimits voltageLimits,
            Double branchLoadingLimitPercent,
            Boolean generateDiagram,
            DiagramType diagramType,
            List<ElementAdjustment> adjustments,
            List<ContingencySpec> contingencies) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SimulationErrorPayload(
            SimulationErrorCode code,
            String message,
            boolean retryable,
            String reason,
            Map<String, Object> details) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SimulationTaskStatusView(
            String taskId,
            SimulationTaskStatus status,
            int progressPercent,
            String updatedAt,
            SimulationErrorPayload error) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InternalSimulationErrorResponse(
            SimulationErrorCode simulationErrorCode,
            String message,
            String traceId,
            boolean retryable,
            Map<String, Object> details) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CancelResponse(
            String taskId,
            boolean cancelRequested,
            String state,
            String acceptedAt) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SimulationTaskResponse(
            String id,
            String tenantId,
            String name,
            SimulationTaskType taskType,
            SimulationTaskStatus status,
            int progressPercent,
            String modelId,
            ModelSourceType modelSourceType,
            ModelFormat modelFormat,
            String modelSha256,
            JsonNode parameters,
            String createdBy,
            String createdAt,
            String startedAt,
            String finishedAt,
            Long durationMs,
            EngineMetadata engine,
            JsonNode result,
            SimulationErrorPayload error,
            String traceId) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SimulationTaskPageResponse(
            List<SimulationTaskResponse> items,
            long total,
            int page,
            int size) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GridModelResponse(
            String id,
            String tenantId,
            String name,
            ModelSourceType sourceType,
            BuiltInCase builtInCase,
            ModelFormat format,
            String objectKey,
            String sha256,
            long sizeBytes,
            int busCount,
            int branchCount,
            int generatorCount,
            boolean deleted,
            String createdAt) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GridModelPageResponse(
            List<GridModelResponse> items,
            long total,
            int page,
            int size) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Violation(
            String violationId,
            String phase,
            String contingencyId,
            ViolationType type,
            String elementId,
            String elementName,
            double value,
            double limit,
            String unit,
            ViolationSeverity severity) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DiagramReference(
            DiagramType type,
            String objectKey,
            String sha256) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SimulationResult(
            String schemaVersion,
            String taskId,
            SimulationTaskType taskType,
            String modelId,
            String modelSha256,
            String generatedAt,
            EngineMetadata engine,
            JsonNode loadFlow,
            JsonNode securityAnalysis,
            List<Violation> violations,
            DiagramReference diagram) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TaskResultSummary(
            boolean converged,
            int iterationCount,
            double totalGenerationMw,
            double totalLoadMw,
            double totalLossMw,
            int busCount,
            int branchCount,
            int violationCount,
            int contingencyCount,
            int failedContingencyCount) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TaskResultReference(
            String resultObjectKey,
            String resultSha256,
            DiagramReference diagram,
            TaskResultSummary summary) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ModelRef(
            String modelId,
            ModelSourceType sourceType,
            ModelFormat format,
            BuiltInCase builtInCase,
            String objectKey,
            String sha256,
            long sizeBytes) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SimTaskRequestMessage(
            String schemaVersion,
            String messageId,
            String taskId,
            String tenantId,
            String requestedBy,
            String traceId,
            int attempt,
            String createdAt,
            SimulationTaskType taskType,
            ModelRef model,
            JsonNode parameters) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SimTaskResponseMessage(
            String schemaVersion,
            String messageId,
            String taskId,
            String tenantId,
            String traceId,
            int attempt,
            SimulationTaskStatus status,
            int progressPercent,
            String emittedAt,
            String startedAt,
            String finishedAt,
            Long durationMs,
            EngineMetadata engine,
            TaskResultReference result,
            SimulationErrorPayload error) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SimulationTaskStatusEvent(
            String eventType,
            String taskId,
            String tenantId,
            SimulationTaskStatus status,
            int progressPercent,
            String updatedAt,
            String errorCode,
            String traceId) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SimulationViolationEvent(
            String eventId,
            String eventType,
            String tenantId,
            String taskId,
            String modelId,
            String occurredAt,
            ViolationSeverity severity,
            ViolationType violationType,
            String phase,
            String contingencyId,
            String elementId,
            String elementName,
            double value,
            double limit,
            String unit,
            String message) {
    }

    /**
     * 7-field frozen user-facing error envelope.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SimulationErrorResponse(
            int status,
            String message,
            int errorCode,
            long timestamp,
            SimulationErrorCode simulationErrorCode,
            String traceId,
            Map<String, Object> details) {
    }
}
