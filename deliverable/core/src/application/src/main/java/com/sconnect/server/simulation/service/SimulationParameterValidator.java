// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.queue.util.ScCoreComponent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.model.CoreSimulationContracts.AdjustmentElementType;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ContingencyElementType;
import com.sconnect.server.simulation.model.CoreSimulationContracts.DiagramType;
import com.sconnect.server.simulation.model.CoreSimulationContracts.LoadFlowMode;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskType;
import com.sconnect.server.simulation.model.CoreSimulationException;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Strict P1..P6 parameter validation for POST /api/simulation/tasks.
 * Feature gates (501) are evaluated before field-level validation, per contract §3.3.
 */
@ScCoreComponent
@Service
public class SimulationParameterValidator {

    private final CoreSimulationProperties properties;

    public SimulationParameterValidator(CoreSimulationProperties properties) {
        this.properties = properties;
    }

    public record ValidatedTaskRequest(String name,
                                       SimulationTaskType taskType,
                                       UUID modelId,
                                       ObjectNode parameters) {
    }

    /**
     * Extracts the modelId needed for the P3 lookup (404/403) that precedes 501 and 400 checks.
     */
    public static UUID extractModelId(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw CoreSimulationException.badRequest("Request body must be a JSON object",
                    "body", null, "JSON object");
        }
        JsonNode node = body.get("modelId");
        if (node == null || node.isNull()) {
            throw CoreSimulationException.badRequest("modelId is required",
                    "modelId", null, "UUID");
        }
        if (!node.isTextual()) {
            throw CoreSimulationException.badRequest("modelId must be a UUID",
                    "modelId", node, "UUID");
        }
        try {
            return UUID.fromString(node.asText());
        } catch (IllegalArgumentException e) {
            throw CoreSimulationException.badRequest("modelId must be a UUID",
                    "modelId", node.asText(), "UUID");
        }
    }

    public void checkFeatureGates(JsonNode body) {
        if (body == null || !body.isObject()) {
            return;
        }
        JsonNode taskTypeNode = body.get("taskType");
        if (taskTypeNode != null && taskTypeNode.isTextual()
                && SimulationTaskType.N1_SECURITY_ANALYSIS.name().equals(taskTypeNode.asText())
                && !properties.isN1Enabled()) {
            throw CoreSimulationException.featureNotAvailable("n1Enabled");
        }
        JsonNode parameters = body.get("parameters");
        if (parameters != null && parameters.isObject()) {
            JsonNode adjustments = parameters.get("adjustments");
            if (adjustments != null && !adjustments.isNull()
                    && !(adjustments.isArray() && adjustments.isEmpty())
                    && !properties.isAdjustmentsEnabled()) {
                throw CoreSimulationException.featureNotAvailable("adjustments");
            }
        }
    }

    public ValidatedTaskRequest validate(JsonNode body) {
        checkFeatureGates(body);
        if (body == null || !body.isObject()) {
            throw CoreSimulationException.badRequest("Request body must be a JSON object",
                    "body", null, "JSON object");
        }

        String name = validateName(body.get("name"));
        SimulationTaskType taskType = validateTaskType(body.get("taskType"));
        UUID modelId = extractModelId(body);

        JsonNode parameters = body.get("parameters");
        if (parameters == null || !parameters.isObject()) {
            throw CoreSimulationException.badRequest("parameters is required",
                    "parameters", parameters, "object");
        }

        LoadFlowMode mode = validateMode(parameters);
        double tolerance = validateDoubleRange(parameters, "tolerance", 1e-6,
                1e-9, 1e-2, "[1e-9, 0.01]");
        int maxIterations = validateMaxIterations(parameters);
        double loadScale = validateDoubleRange(parameters, "loadScale", 1.0,
                0.1, 5.0, "[0.1, 5.0]");
        String slackBusId = validateSlackBusIdNode(parameters);
        VoltageLimitsResult limits = validateVoltageLimits(parameters);
        double branchLoadingLimitPercent = validateDoubleRange(parameters,
                "branchLoadingLimitPercent", 100.0, 50.0, 200.0, "[50.0, 200.0]");
        boolean requestedDiagram = validateBoolean(parameters, "generateDiagram", false);
        DiagramType diagramType = validateDiagramType(parameters);
        boolean effectiveGenerateDiagram = properties.isDiagramEnabled() && requestedDiagram;

        if (taskType == SimulationTaskType.LOAD_FLOW) {
            if (parameters.has("contingencies") || (body.has("contingencies") && !body.get("contingencies").isNull())) {
                JsonNode rejected = body.has("contingencies") ? body.get("contingencies") : parameters.get("contingencies");
                throw CoreSimulationException.badRequest(
                        "contingencies is not allowed for LOAD_FLOW",
                        "contingencies", rejected, "absent");
            }
        }

        com.fasterxml.jackson.databind.node.ArrayNode adjustmentsNode = validateAdjustments(parameters);

        com.fasterxml.jackson.databind.node.ArrayNode contingenciesNode = null;
        if (taskType == SimulationTaskType.N1_SECURITY_ANALYSIS) {
            contingenciesNode = validateContingencies(parameters);
        }

        ObjectNode normalized = JsonNodeFactory.instance.objectNode();
        normalized.put("mode", mode.name());
        normalized.put("tolerance", tolerance);
        normalized.put("maxIterations", maxIterations);
        normalized.put("loadScale", loadScale);
        if (slackBusId == null) {
            normalized.putNull("slackBusId");
        } else {
            normalized.put("slackBusId", slackBusId);
        }
        ObjectNode limitsNode = normalized.putObject("voltageLimits");
        limitsNode.put("minPu", limits.minPu());
        limitsNode.put("maxPu", limits.maxPu());
        normalized.put("branchLoadingLimitPercent", branchLoadingLimitPercent);
        normalized.put("generateDiagram", effectiveGenerateDiagram);
        normalized.put("diagramType", diagramType.name());
        if (adjustmentsNode != null && !adjustmentsNode.isEmpty()) {
            normalized.set("adjustments", adjustmentsNode);
        }
        if (contingenciesNode != null) {
            normalized.set("contingencies", contingenciesNode);
        }

        return new ValidatedTaskRequest(name.trim(), taskType, modelId, normalized);
    }

    public void validateSlackBusId(String slackBusId, Set<String> modelBusIds) {
        if (slackBusId == null || slackBusId.isBlank()) {
            return;
        }
        if (modelBusIds == null || modelBusIds.isEmpty()) {
            return;
        }
        if (!modelBusIds.contains(slackBusId)) {
            throw CoreSimulationException.badRequest(
                    "slackBusId does not exist in the target model",
                    "slackBusId", slackBusId, "existing bus id in model");
        }
    }

    private static String validateName(JsonNode node) {
        if (node == null || node.isNull()) {
            throw CoreSimulationException.badRequest("name is required",
                    "name", null, "1..128 non-blank characters");
        }
        if (!node.isTextual()) {
            throw CoreSimulationException.badRequest("name must be a string",
                    "name", node, "1..128 non-blank characters");
        }
        String value = node.asText();
        if (value.isBlank() || value.trim().isEmpty()) {
            throw CoreSimulationException.badRequest("name must not be blank",
                    "name", value, "1..128 non-blank characters");
        }
        if (value.length() > 128) {
            throw CoreSimulationException.badRequest("name exceeds 128 characters",
                    "name", value, "1..128 non-blank characters");
        }
        return value;
    }

    private static SimulationTaskType validateTaskType(JsonNode node) {
        if (node == null || node.isNull()) {
            throw CoreSimulationException.badRequest("taskType is required",
                    "taskType", null, "LOAD_FLOW or N1_SECURITY_ANALYSIS");
        }
        if (!node.isTextual()) {
            throw CoreSimulationException.badRequest("taskType must be an enum value",
                    "taskType", node, "LOAD_FLOW or N1_SECURITY_ANALYSIS");
        }
        try {
            return SimulationTaskType.valueOf(node.asText());
        } catch (IllegalArgumentException e) {
            throw CoreSimulationException.badRequest("taskType is invalid",
                    "taskType", node.asText(), "LOAD_FLOW or N1_SECURITY_ANALYSIS");
        }
    }

    private static LoadFlowMode validateMode(JsonNode parameters) {
        JsonNode node = parameters.get("mode");
        if (node == null || node.isNull()) {
            throw CoreSimulationException.badRequest("mode is required",
                    "mode", null, "AC or DC");
        }
        if (!node.isTextual()) {
            throw CoreSimulationException.badRequest("mode must be an enum value",
                    "mode", node, "AC or DC");
        }
        try {
            return LoadFlowMode.valueOf(node.asText());
        } catch (IllegalArgumentException e) {
            throw CoreSimulationException.badRequest("mode is invalid",
                    "mode", node.asText(), "AC or DC");
        }
    }

    private static double validateDoubleRange(JsonNode parameters,
                                              String field,
                                              double defaultValue,
                                              double min,
                                              double max,
                                              String expected) {
        JsonNode node = parameters.get(field);
        double value;
        if (node == null || node.isNull()) {
            value = defaultValue;
        } else if (!node.isNumber()) {
            throw CoreSimulationException.badRequest(field + " must be a number",
                    field, node, expected);
        } else {
            value = node.asDouble();
        }
        if (Double.isNaN(value) || Double.isInfinite(value) || value < min || value > max) {
            throw CoreSimulationException.badRequest(
                    "Invalid load flow parameter: " + field + " must be " + expected,
                    field, value, expected);
        }
        return value;
    }

    private static int validateMaxIterations(JsonNode parameters) {
        JsonNode node = parameters.get("maxIterations");
        int value;
        if (node == null || node.isNull()) {
            value = 30;
        } else if (!node.isIntegralNumber()) {
            throw CoreSimulationException.badRequest("maxIterations must be an integer",
                    "maxIterations", node, "[1, 1000]");
        } else {
            value = node.asInt();
        }
        if (value < 1 || value > 1000) {
            throw CoreSimulationException.badRequest(
                    "Invalid load flow parameter: maxIterations must be in [1, 1000]",
                    "maxIterations", value, "[1, 1000]");
        }
        return value;
    }

    private static String validateSlackBusIdNode(JsonNode parameters) {
        JsonNode node = parameters.get("slackBusId");
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isTextual()) {
            throw CoreSimulationException.badRequest("slackBusId must be a string or null",
                    "slackBusId", node, "non-empty string or null");
        }
        String value = node.asText();
        if (value.isBlank()) {
            throw CoreSimulationException.badRequest("slackBusId must not be blank",
                    "slackBusId", value, "non-empty string or null");
        }
        return value;
    }

    private record VoltageLimitsResult(double minPu, double maxPu) {
    }

    private static VoltageLimitsResult validateVoltageLimits(JsonNode parameters) {
        JsonNode limits = parameters.get("voltageLimits");
        double minPu = 0.95;
        double maxPu = 1.05;
        if (limits != null && !limits.isNull()) {
            if (!limits.isObject()) {
                throw CoreSimulationException.badRequest("voltageLimits must be an object",
                        "voltageLimits", limits, "object");
            }
            JsonNode minNode = limits.get("minPu");
            if (minNode != null && !minNode.isNull()) {
                if (!minNode.isNumber()) {
                    throw CoreSimulationException.badRequest("voltageLimits.minPu must be a number",
                            "voltageLimits.minPu", minNode, "(0, 2.0)");
                }
                minPu = minNode.asDouble();
            }
            JsonNode maxNode = limits.get("maxPu");
            if (maxNode != null && !maxNode.isNull()) {
                if (!maxNode.isNumber()) {
                    throw CoreSimulationException.badRequest("voltageLimits.maxPu must be a number",
                            "voltageLimits.maxPu", maxNode, "(0, 2.0)");
                }
                maxPu = maxNode.asDouble();
            }
        }
        if (!(minPu > 0.0 && minPu < 2.0)) {
            throw CoreSimulationException.badRequest(
                    "Invalid load flow parameter: voltageLimits.minPu must be in (0, 2.0)",
                    "voltageLimits.minPu", minPu, "(0, 2.0)");
        }
        if (!(maxPu > 0.0 && maxPu < 2.0)) {
            throw CoreSimulationException.badRequest(
                    "Invalid load flow parameter: voltageLimits.maxPu must be in (0, 2.0)",
                    "voltageLimits.maxPu", maxPu, "(0, 2.0)");
        }
        if (minPu >= maxPu) {
            throw CoreSimulationException.badRequest(
                    "voltageLimits.minPu must be less than voltageLimits.maxPu",
                    "voltageLimits", "minPu=" + minPu + ",maxPu=" + maxPu, "minPu < maxPu");
        }
        return new VoltageLimitsResult(minPu, maxPu);
    }

    private static boolean validateBoolean(JsonNode parameters, String field, boolean defaultValue) {
        JsonNode node = parameters.get(field);
        if (node == null || node.isNull()) {
            return defaultValue;
        }
        if (!node.isBoolean()) {
            throw CoreSimulationException.badRequest(field + " must be a boolean",
                    field, node, "boolean");
        }
        return node.asBoolean();
    }

    private static DiagramType validateDiagramType(JsonNode parameters) {
        JsonNode node = parameters.get("diagramType");
        if (node == null || node.isNull()) {
            return DiagramType.SLD;
        }
        if (!node.isTextual()) {
            throw CoreSimulationException.badRequest("diagramType must be an enum value",
                    "diagramType", node, "SLD or NAD");
        }
        try {
            return DiagramType.valueOf(node.asText());
        } catch (IllegalArgumentException e) {
            throw CoreSimulationException.badRequest("diagramType is invalid",
                    "diagramType", node.asText(), "SLD or NAD");
        }
    }

    private com.fasterxml.jackson.databind.node.ArrayNode validateAdjustments(JsonNode parameters) {
        JsonNode adjustments = parameters.get("adjustments");
        if (adjustments == null || adjustments.isNull()) {
            return null;
        }
        if (!adjustments.isArray()) {
            throw CoreSimulationException.badRequest("adjustments must be an array",
                    "adjustments", adjustments, "array of 0..200 items");
        }
        if (adjustments.isEmpty()) {
            return null;
        }
        if (!properties.isAdjustmentsEnabled()) {
            throw CoreSimulationException.featureNotAvailable("adjustments");
        }
        if (adjustments.size() > 200) {
            throw CoreSimulationException.badRequest("adjustments exceeds 200 items",
                    "parameters.adjustments", adjustments.size(), "0..200 items");
        }
        com.fasterxml.jackson.databind.node.ArrayNode array = JsonNodeFactory.instance.arrayNode();
        Set<String> elementIds = new HashSet<>();
        for (int i = 0; i < adjustments.size(); i++) {
            JsonNode item = adjustments.get(i);
            String path = "adjustments[" + i + "]";
            if (item == null || !item.isObject()) {
                throw CoreSimulationException.badRequest("adjustment item must be an object",
                        path, item, "element adjustment object");
            }
            JsonNode elementType = item.get("elementType");
            if (elementType == null || !elementType.isTextual()) {
                throw CoreSimulationException.badRequest("adjustment elementType is required",
                        path + ".elementType", elementType, "LOAD or GENERATOR");
            }
            try {
                AdjustmentElementType.valueOf(elementType.asText());
            } catch (IllegalArgumentException e) {
                throw CoreSimulationException.badRequest("adjustment elementType is invalid",
                        path + ".elementType", elementType.asText(), "LOAD or GENERATOR");
            }
            JsonNode elementId = item.get("elementId");
            if (elementId == null || !elementId.isTextual() || elementId.asText().isBlank()) {
                throw CoreSimulationException.badRequest("adjustment elementId is required",
                        path + ".elementId", elementId, "non-empty string");
            }
            if (!elementIds.add(elementId.asText())) {
                throw CoreSimulationException.badRequest("adjustment elementId must be unique",
                        path + ".elementId", elementId.asText(), "unique elementId");
            }
            JsonNode targetP = item.get("targetPMw");
            if (targetP == null || !targetP.isNumber()) {
                throw CoreSimulationException.badRequest("adjustment targetPMw is required",
                        path + ".targetPMw", targetP, "number in [-10000, 10000]");
            }
            double targetPMw = targetP.asDouble();
            if (Double.isNaN(targetPMw) || Double.isInfinite(targetPMw)
                    || targetPMw < -10000 || targetPMw > 10000) {
                throw CoreSimulationException.badRequest("adjustment targetPMw out of range",
                        path + ".targetPMw", targetPMw, "[-10000, 10000]");
            }
            JsonNode targetQ = item.get("targetQMvar");
            Double targetQMvar = null;
            if (targetQ != null && !targetQ.isNull()) {
                if (!targetQ.isNumber()) {
                    throw CoreSimulationException.badRequest("adjustment targetQMvar must be a number or null",
                            path + ".targetQMvar", targetQ, "number or null");
                }
                targetQMvar = targetQ.asDouble();
                if (Double.isNaN(targetQMvar) || Double.isInfinite(targetQMvar)) {
                    throw CoreSimulationException.badRequest("adjustment targetQMvar must be finite",
                            path + ".targetQMvar", targetQMvar, "finite number or null");
                }
            }
            ObjectNode copy = JsonNodeFactory.instance.objectNode();
            copy.put("elementType", elementType.asText());
            copy.put("elementId", elementId.asText());
            copy.put("targetPMw", targetPMw);
            if (targetQMvar == null) {
                copy.putNull("targetQMvar");
            } else {
                copy.put("targetQMvar", targetQMvar);
            }
            array.add(copy);
        }
        return array;
    }

    private static com.fasterxml.jackson.databind.node.ArrayNode validateContingencies(JsonNode parameters) {
        JsonNode contingencies = parameters.get("contingencies");
        if (contingencies == null || contingencies.isNull()
                || !contingencies.isArray() || contingencies.isEmpty()) {
            throw CoreSimulationException.invalidContingencySet(
                    "contingencies must contain 1..200 items",
                    "parameters.contingencies", contingencies, "array of 1..200 contingency items");
        }
        if (contingencies.size() > 200) {
            throw CoreSimulationException.badRequest(
                    "contingencies exceeds 200 items",
                    "parameters.contingencies", contingencies.size(), "array of 1..200 contingency items");
        }
        Set<String> ids = new HashSet<>();
        com.fasterxml.jackson.databind.node.ArrayNode array = JsonNodeFactory.instance.arrayNode();
        for (int i = 0; i < contingencies.size(); i++) {
            JsonNode item = contingencies.get(i);
            String itemPath = "parameters.contingencies[" + i + "]";
            if (item == null || !item.isObject()) {
                throw CoreSimulationException.invalidContingencySet(
                        "contingency item must be an object",
                        itemPath, item, "contingency object", i, null);
            }
            JsonNode contingencyId = requireContingencyField(item, itemPath, "contingencyId", "1..64 characters");
            JsonNode elementId = requireContingencyField(item, itemPath, "elementId", "non-empty string");
            JsonNode elementType = requireContingencyField(item, itemPath, "elementType", "BRANCH or TRANSFORMER");

            String contingencyIdText = contingencyId.asText();
            if (contingencyIdText.isBlank() || contingencyIdText.length() > 64) {
                throw CoreSimulationException.invalidContingencySet(
                        "contingencyId is required (1..64 chars)",
                        itemPath + ".contingencyId", contingencyIdText, "1..64 characters", i, null);
            }
            if (!ids.add(contingencyIdText)) {
                throw CoreSimulationException.invalidContingencySet(
                        "contingencyId must be unique",
                        itemPath + ".contingencyId", contingencyIdText, "unique contingencyId", i, contingencyIdText);
            }
            String elementIdText = elementId.asText();
            if (elementIdText.isBlank()) {
                throw CoreSimulationException.invalidContingencySet(
                        "contingency elementId is required",
                        itemPath + ".elementId", elementIdText, "non-empty string", i, contingencyIdText);
            }
            String elementTypeText = elementType.asText();
            try {
                ContingencyElementType.valueOf(elementTypeText);
            } catch (IllegalArgumentException e) {
                throw CoreSimulationException.invalidContingencySet(
                        "contingency elementType is invalid",
                        itemPath + ".elementType", elementTypeText, "BRANCH or TRANSFORMER", i, contingencyIdText);
            }
            ObjectNode copy = JsonNodeFactory.instance.objectNode();
            copy.put("contingencyId", contingencyIdText);
            copy.put("elementId", elementIdText);
            copy.put("elementType", elementTypeText);
            array.add(copy);
        }
        return array;
    }

    /**
     * Missing (or explicitly null) required contingency fields are schema violations (SIM-400-001)
     * whose {@code details.field} points at {@code parameters.contingencies[i].<field>}.
     */
    private static JsonNode requireContingencyField(JsonNode item, String itemPath, String field, String expected) {
        JsonNode node = item.get(field);
        if (node == null || node.isNull()) {
            throw CoreSimulationException.badRequest(
                    "contingency " + field + " is required",
                    itemPath + "." + field, null, expected);
        }
        if (!node.isTextual()) {
            throw CoreSimulationException.badRequest(
                    "contingency " + field + " must be a string",
                    itemPath + "." + field, node, expected);
        }
        return node;
    }
}
