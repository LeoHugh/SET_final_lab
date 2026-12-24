package com.sconnect.simulation.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Frozen v1.0 DTOs of openapi-simulation.v1.json and asyncapi-simulation.v1.json.
 * Field names are byte-for-byte aligned with the published contracts.
 */
public final class SimulationContracts {

    private SimulationContracts() {
    }

    public static final String SCHEMA_VERSION = "1.0";

    // --- enums (serialized by name) ---

    public enum SimulationTaskStatus {
        PENDING, RUNNING, SUCCEEDED, FAILED, TIMEOUT, CANCELLED
    }

    public enum SimulationTaskType {
        LOAD_FLOW, N1_SECURITY_ANALYSIS
    }

    public enum LoadFlowMode {
        AC, DC
    }

    public enum ViolationType {
        BUS_UNDER_VOLTAGE, BUS_OVER_VOLTAGE, BRANCH_OVERLOAD
    }

    public enum ViolationSeverity {
        CRITICAL, MAJOR, MINOR, WARNING, INDETERMINATE
    }

    // --- REST DTOs ---

    public record BuiltInCaseDescriptor(
            String caseCode,
            String name,
            String format,
            int busCount,
            int branchCount,
            int generatorCount,
            String sha256,
            long sizeBytes) {
    }

    public record Features(
            boolean customModelUpload,
            boolean loadFlow,
            boolean n1SecurityAnalysis,
            boolean diagram,
            boolean cancel) {
    }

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

    public record EngineMetadata(
            String powsyblVersion,
            String solverName,
            String solverVersion,
            String jvmVersion) {
    }

    public record SimulationErrorPayload(
            String code,
            String message,
            boolean retryable,
            String reason,
            Map<String, Object> details) {
    }

    public record SimulationTaskStatusView(
            String taskId,
            SimulationTaskStatus status,
            int progressPercent,
            String updatedAt,
            SimulationErrorPayload error) {
    }

    public record InternalSimulationErrorResponse(
            String simulationErrorCode,
            String message,
            String traceId,
            boolean retryable,
            Map<String, Object> details) {
    }

    public record CancelResponse(
            String taskId,
            boolean cancelRequested,
            String state,
            String acceptedAt) {
    }

    // --- Custom model validation DTOs (PBI-07) ---

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ModelValidationRequest(
            String format,
            String objectKey,
            String sha256) {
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
    }

    public record ModelValidationResponse(
            int busCount,
            int branchCount,
            int generatorCount,
            ElementSummary elementSummary) {
    }

    public record BusResultDto(
            String busId,
            String name,
            Double nominalKv,
            Double voltageKv,
            Double voltagePu,
            Double angleDeg) {
    }

    public record BranchResultDto(
            String branchId,
            String name,
            String fromBusId,
            String toBusId,
            Double pFromMw,
            Double qFromMvar,
            Double pToMw,
            Double qToMvar,
            Double loadingPercent) {
    }

    public record LoadFlowSummary(
            double totalGenerationMw,
            double totalLoadMw,
            double totalLossMw,
            int busCount,
            int branchCount) {
    }

    public record LoadFlowResultDto(
            LoadFlowMode mode,
            boolean converged,
            int iterationCount,
            LoadFlowSummary summary,
            List<BusResultDto> buses,
            List<BranchResultDto> branches) {
    }

    public record ViolationDto(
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

    public record DiagramReference(
            String type,
            String objectKey,
            String sha256) {
    }

    public record SimulationResult(
            String schemaVersion,
            String taskId,
            SimulationTaskType taskType,
            String modelId,
            String modelSha256,
            String generatedAt,
            EngineMetadata engine,
            LoadFlowResultDto loadFlow,
            Object securityAnalysis,
            List<ViolationDto> violations,
            DiagramReference diagram) {
    }

    // --- Kafka message DTOs ---

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ModelRef(
            String modelId,
            String sourceType,
            String format,
            String builtInCase,
            String objectKey,
            String sha256,
            long sizeBytes) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record VoltageLimitsDto(
            Double minPu,
            Double maxPu) {
    }

    /**
     * Local operating-condition override of a single element target value (PBI-08).
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ElementAdjustment(
            String elementType,
            String elementId,
            double targetPMw,
            Double targetQMvar) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LoadFlowRequestParameters(
            String mode,
            Double tolerance,
            Integer maxIterations,
            Double loadScale,
            String slackBusId,
            VoltageLimitsDto voltageLimits,
            Double branchLoadingLimitPercent,
            Boolean generateDiagram,
            String diagramType,
            List<ElementAdjustment> adjustments) {

        public LoadFlowRequestParameters {
            adjustments = normalizeAdjustments(adjustments);
        }

        /**
         * Sprint 1 compatible constructor without adjustments.
         */
        public LoadFlowRequestParameters(String mode,
                                         Double tolerance,
                                         Integer maxIterations,
                                         Double loadScale,
                                         String slackBusId,
                                         VoltageLimitsDto voltageLimits,
                                         Double branchLoadingLimitPercent,
                                         Boolean generateDiagram,
                                         String diagramType) {
            this(mode, tolerance, maxIterations, loadScale, slackBusId, voltageLimits,
                    branchLoadingLimitPercent, generateDiagram, diagramType, List.of());
        }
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
            LoadFlowRequestParameters parameters) {
    }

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

    public record TaskResultReference(
            String resultObjectKey,
            String resultSha256,
            Object diagram,
            TaskResultSummary summary) {
    }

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

    /**
     * Fully defaulted and validated load flow parameters derived from the request payload.
     */
    public record NormalizedLoadFlowParameters(
            LoadFlowMode mode,
            double tolerance,
            int maxIterations,
            double loadScale,
            String slackBusId,
            double minPu,
            double maxPu,
            double branchLoadingLimitPercent,
            boolean generateDiagram,
            String diagramType,
            List<ElementAdjustment> adjustments) {

        public NormalizedLoadFlowParameters {
            adjustments = normalizeAdjustments(adjustments);
        }

        /**
         * Sprint 1 compatible constructor without adjustments.
         */
        public NormalizedLoadFlowParameters(LoadFlowMode mode,
                                            double tolerance,
                                            int maxIterations,
                                            double loadScale,
                                            String slackBusId,
                                            double minPu,
                                            double maxPu,
                                            double branchLoadingLimitPercent,
                                            boolean generateDiagram,
                                            String diagramType) {
            this(mode, tolerance, maxIterations, loadScale, slackBusId, minPu, maxPu,
                    branchLoadingLimitPercent, generateDiagram, diagramType, List.of());
        }
    }

    private static List<ElementAdjustment> normalizeAdjustments(List<ElementAdjustment> adjustments) {
        if (adjustments == null || adjustments.isEmpty()) {
            return List.of();
        }
        return Collections.unmodifiableList(new ArrayList<>(adjustments));
    }
}
