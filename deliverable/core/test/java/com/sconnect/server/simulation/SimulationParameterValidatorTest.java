// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorCode;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskType;
import com.sconnect.server.simulation.model.CoreSimulationException;
import com.sconnect.server.simulation.service.SimulationParameterValidator;
import com.sconnect.server.simulation.service.SimulationParameterValidator.ValidatedTaskRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@code 6N+1} boundary matrix (1 nominal baseline + 6 boundaries for each of 6 fields = 37 cases),
 * coupling boundaries, P3/P4 precedence and strict name/slackBusId checks for
 * {@link SimulationParameterValidator}.
 */
class SimulationParameterValidatorTest {

    private static final UUID MODEL_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    private CoreSimulationProperties properties;
    private SimulationParameterValidator validator;

    @BeforeEach
    void setUp() {
        properties = new CoreSimulationProperties();
        validator = new SimulationParameterValidator(properties);
    }

    // --- builders & assertions ---

    private static ObjectNode baseBody() {
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.put("name", "Nominal baseline");
        body.put("taskType", "LOAD_FLOW");
        body.put("modelId", MODEL_ID.toString());
        ObjectNode parameters = body.putObject("parameters");
        parameters.put("mode", "AC");
        return body;
    }

    private static void putScalar(ObjectNode target, String field, Object value) {
        if (value instanceof Double d) {
            target.put(field, d);
        } else if (value instanceof Integer i) {
            target.put(field, i);
        } else if (value instanceof String s) {
            target.put(field, s);
        } else {
            throw new IllegalArgumentException("Unsupported scalar test value: " + value);
        }
    }

    private void assertRejected(JsonNode body, String expectedField, String messagePart) {
        assertThatThrownBy(() -> validator.validate(body))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT);
                    assertThat(e.getSimulationErrorCode().getCode()).isEqualTo("SIM-400-001");
                    assertThat(e.getHttpStatus()).isEqualTo(400);
                    assertThat(e.getDetails()).containsEntry("field", expectedField);
                    assertThat(e.getMessage()).contains(messagePart);
                });
    }

    private void assertFeatureNotAvailable(JsonNode body, String expectedField) {
        assertThatThrownBy(() -> validator.validate(body))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.FEATURE_NOT_AVAILABLE);
                    assertThat(e.getSimulationErrorCode().getCode()).isEqualTo("SIM-501-001");
                    assertThat(e.getHttpStatus()).isEqualTo(501);
                    assertThat(e.getDetails()).containsEntry("field", expectedField);
                    assertThat(e.getMessage()).contains("not available");
                });
    }

    // --- 1 nominal baseline ---

    @Test
    void nominalBaselineUsesDocumentedDefaults() {
        ValidatedTaskRequest request = validator.validate(baseBody());

        assertThat(request.name()).isEqualTo("Nominal baseline");
        assertThat(request.taskType()).isEqualTo(SimulationTaskType.LOAD_FLOW);
        assertThat(request.modelId()).isEqualTo(MODEL_ID);

        ObjectNode parameters = request.parameters();
        assertThat(parameters.size()).isEqualTo(9);
        assertThat(parameters.get("mode").asText()).isEqualTo("AC");
        assertThat(parameters.get("tolerance").asDouble()).isEqualTo(1e-6);
        assertThat(parameters.get("maxIterations").asInt()).isEqualTo(30);
        assertThat(parameters.get("loadScale").asDouble()).isEqualTo(1.0);
        assertThat(parameters.get("slackBusId").isNull()).isTrue();
        assertThat(parameters.get("branchLoadingLimitPercent").asDouble()).isEqualTo(100.0);
        assertThat(parameters.get("generateDiagram").asBoolean()).isFalse();
        assertThat(parameters.get("diagramType").asText()).isEqualTo("SLD");
        assertThat(parameters.get("voltageLimits").get("minPu").asDouble()).isEqualTo(0.95);
        assertThat(parameters.get("voltageLimits").get("maxPu").asDouble()).isEqualTo(1.05);
        assertThat(parameters.has("adjustments")).isFalse();
        assertThat(parameters.has("contingencies")).isFalse();
    }

    // --- 6 fields x 6 boundaries = 36 ---

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("sixNBoundaryCases")
    void sixNBoundaryMatrix(String label,
                            Consumer<ObjectNode> customizer,
                            boolean expectValid,
                            String expectedField,
                            Object expectedValue) {
        ObjectNode body = baseBody();
        ObjectNode parameters = (ObjectNode) body.get("parameters");
        customizer.accept(parameters);

        if (expectValid) {
            ValidatedTaskRequest request = validator.validate(body);
            JsonNode node = request.parameters();
            for (String part : expectedField.split("\\.")) {
                node = node.path(part);
            }
            assertThat(node.isNumber()).as("normalized value at %s", expectedField).isTrue();
            assertThat(node.asDouble()).isEqualTo(((Number) expectedValue).doubleValue());
        } else {
            assertRejected(body, expectedField, expectedField);
        }
    }

    private static Stream<Arguments> sixNBoundaryCases() {
        List<Arguments> cases = new ArrayList<>();

        // tolerance in [1e-9, 0.01]
        cases.add(scalarCase("tolerance accepts lower bound 1e-9", "tolerance", 1e-9, true));
        cases.add(scalarCase("tolerance accepts upper bound 0.01", "tolerance", 0.01, true));
        cases.add(scalarCase("tolerance rejects just below lower bound", "tolerance", 9.9e-10, false));
        cases.add(scalarCase("tolerance rejects just above upper bound", "tolerance", 0.0100000001, false));
        cases.add(scalarCase("tolerance rejects textual value", "tolerance", "0.000001", false));
        cases.add(scalarCase("tolerance rejects NaN", "tolerance", Double.NaN, false));

        // maxIterations in [1, 1000]
        cases.add(scalarCase("maxIterations accepts minimum 1", "maxIterations", 1, true));
        cases.add(scalarCase("maxIterations accepts maximum 1000", "maxIterations", 1000, true));
        cases.add(scalarCase("maxIterations rejects 0", "maxIterations", 0, false));
        cases.add(scalarCase("maxIterations rejects 1001", "maxIterations", 1001, false));
        cases.add(scalarCase("maxIterations rejects fractional value", "maxIterations", 3.5, false));
        cases.add(scalarCase("maxIterations rejects textual value", "maxIterations", "30", false));

        // loadScale in [0.1, 5.0]
        cases.add(scalarCase("loadScale accepts lower bound 0.1", "loadScale", 0.1, true));
        cases.add(scalarCase("loadScale accepts upper bound 5.0", "loadScale", 5.0, true));
        cases.add(scalarCase("loadScale rejects just below lower bound", "loadScale", 0.0999999, false));
        cases.add(scalarCase("loadScale rejects just above upper bound", "loadScale", 5.0000001, false));
        cases.add(scalarCase("loadScale rejects textual value", "loadScale", "1.0", false));
        cases.add(scalarCase("loadScale rejects NaN", "loadScale", Double.NaN, false));

        // branchLoadingLimitPercent in [50.0, 200.0]
        cases.add(scalarCase("branchLoadingLimitPercent accepts lower bound 50", "branchLoadingLimitPercent", 50.0, true));
        cases.add(scalarCase("branchLoadingLimitPercent accepts upper bound 200", "branchLoadingLimitPercent", 200.0, true));
        cases.add(scalarCase("branchLoadingLimitPercent rejects just below lower bound", "branchLoadingLimitPercent", 49.9999, false));
        cases.add(scalarCase("branchLoadingLimitPercent rejects just above upper bound", "branchLoadingLimitPercent", 200.0001, false));
        cases.add(scalarCase("branchLoadingLimitPercent rejects textual value", "branchLoadingLimitPercent", "100", false));
        cases.add(scalarCase("branchLoadingLimitPercent rejects NaN", "branchLoadingLimitPercent", Double.NaN, false));

        // voltageLimits.minPu in (0, 2.0)
        cases.add(voltageCase("voltageLimits.minPu accepts near lower bound", "minPu", 0.0001, null, true));
        cases.add(voltageCase("voltageLimits.minPu accepts near upper bound", "minPu", 1.999, 1.9999, true));
        cases.add(voltageCase("voltageLimits.minPu rejects 0.0", "minPu", 0.0, null, false));
        cases.add(voltageCase("voltageLimits.minPu rejects negative value", "minPu", -0.5, null, false));
        cases.add(voltageCase("voltageLimits.minPu rejects 2.0", "minPu", 2.0, null, false));
        cases.add(voltageCase("voltageLimits.minPu rejects 2.5", "minPu", 2.5, null, false));

        // voltageLimits.maxPu in (0, 2.0)
        cases.add(voltageCase("voltageLimits.maxPu accepts just above default minPu", "maxPu", null, 0.951, true));
        cases.add(voltageCase("voltageLimits.maxPu accepts near upper bound", "maxPu", null, 1.999, true));
        cases.add(voltageCase("voltageLimits.maxPu rejects 0.0", "maxPu", null, 0.0, false));
        cases.add(voltageCase("voltageLimits.maxPu rejects negative value", "maxPu", null, -0.5, false));
        cases.add(voltageCase("voltageLimits.maxPu rejects 2.0", "maxPu", null, 2.0, false));
        cases.add(voltageCase("voltageLimits.maxPu rejects 2.5", "maxPu", null, 2.5, false));

        return cases.stream();
    }

    private static Arguments scalarCase(String label, String field, Object value, boolean valid) {
        return Arguments.of(label,
                (Consumer<ObjectNode>) parameters -> putScalar(parameters, field, value),
                valid,
                field,
                valid ? value : null);
    }

    private static Arguments voltageCase(String label, String field, Object minPu, Object maxPu, boolean valid) {
        Consumer<ObjectNode> customizer = parameters -> {
            ObjectNode limits = parameters.putObject("voltageLimits");
            if (minPu != null) {
                putScalar(limits, "minPu", minPu);
            }
            if (maxPu != null) {
                putScalar(limits, "maxPu", maxPu);
            }
        };
        Object expectedValue = "minPu".equals(field) ? minPu : maxPu;
        return Arguments.of(label, customizer, valid, "voltageLimits." + field, valid ? expectedValue : null);
    }

    // --- coupling boundaries ---

    @Test
    void voltageLimitsMinMustBeStrictlyLessThanMax() {
        ObjectNode equal = baseBody();
        ObjectNode equalLimits = ((ObjectNode) equal.get("parameters")).putObject("voltageLimits");
        equalLimits.put("minPu", 1.0);
        equalLimits.put("maxPu", 1.0);
        assertRejected(equal, "voltageLimits", "must be less than");

        ObjectNode inverted = baseBody();
        ObjectNode invertedLimits = ((ObjectNode) inverted.get("parameters")).putObject("voltageLimits");
        invertedLimits.put("minPu", 1.02);
        invertedLimits.put("maxPu", 0.99);
        assertRejected(inverted, "voltageLimits", "must be less than");
    }

    @Test
    void loadFlowRejectsContingencies() {
        ObjectNode body = baseBody();
        ObjectNode parameters = (ObjectNode) body.get("parameters");
        parameters.putArray("contingencies").addObject()
                .put("contingencyId", "C-1")
                .put("elementId", "LINE-1")
                .put("elementType", "BRANCH");

        assertRejected(body, "contingencies", "contingencies is not allowed for LOAD_FLOW");
    }

    // --- P3/P4 precedence: feature gates (501) before field validation ---

    @Test
    void adjustmentsFeatureGatePrecedesFieldValidation() {
        ObjectNode adjustmentsOnly = baseBody();
        ((ObjectNode) adjustmentsOnly.get("parameters")).putArray("adjustments").addObject()
                .put("elementType", "LOAD")
                .put("elementId", "LOAD-1")
                .put("targetPMw", 10.0);
        assertFeatureNotAvailable(adjustmentsOnly, "adjustments");

        ObjectNode illegalStructureAndOutOfRange = baseBody();
        ObjectNode parameters = (ObjectNode) illegalStructureAndOutOfRange.get("parameters");
        parameters.put("tolerance", 99.0);
        parameters.putArray("adjustments").addObject()
                .put("elementType", "BOGUS")
                .put("elementId", "")
                .put("targetPMw", 999999.0);
        assertFeatureNotAvailable(illegalStructureAndOutOfRange, "adjustments");

        ObjectNode emptyAdjustments = baseBody();
        ((ObjectNode) emptyAdjustments.get("parameters")).putArray("adjustments");
        ValidatedTaskRequest requested = validator.validate(emptyAdjustments);
        assertThat(requested.parameters().has("adjustments")).isFalse();
    }

    @Test
    void n1SecurityAnalysisIsGatedByFeatureFlag() {
        ObjectNode body = baseBody();
        body.put("taskType", "N1_SECURITY_ANALYSIS");

        assertFeatureNotAvailable(body, "n1Enabled");
    }

    @Test
    void n1SecurityAnalysisValidatesContingenciesWhenFeatureEnabled() {
        properties.setN1Enabled(true);
        ObjectNode body = baseBody();
        body.put("taskType", "N1_SECURITY_ANALYSIS");
        ((ObjectNode) body.get("parameters")).putArray("contingencies").addObject()
                .put("contingencyId", "C-1")
                .put("elementId", "LINE-1")
                .put("elementType", "BRANCH");

        ValidatedTaskRequest request = validator.validate(body);

        assertThat(request.taskType()).isEqualTo(SimulationTaskType.N1_SECURITY_ANALYSIS);
        JsonNode contingencies = request.parameters().get("contingencies");
        assertThat(contingencies.size()).isEqualTo(1);
        assertThat(contingencies.get(0).get("contingencyId").asText()).isEqualTo("C-1");
        assertThat(contingencies.get(0).get("elementId").asText()).isEqualTo("LINE-1");
        assertThat(contingencies.get(0).get("elementType").asText()).isEqualTo("BRANCH");
    }

    @Test
    void n1SecurityAnalysisRejectsEmptyAndDuplicateContingencies() {
        properties.setN1Enabled(true);

        ObjectNode empty = baseBody();
        empty.put("taskType", "N1_SECURITY_ANALYSIS");
        ((ObjectNode) empty.get("parameters")).putArray("contingencies");
        assertThatThrownBy(() -> validator.validate(empty))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_CONTINGENCY_SET);
                    assertThat(e.getSimulationErrorCode().getCode()).isEqualTo("SIM-400-005");
                    assertThat(e.getHttpStatus()).isEqualTo(400);
                    assertThat(e.getDetails()).containsEntry("field", "parameters.contingencies");
                });

        ObjectNode duplicate = baseBody();
        duplicate.put("taskType", "N1_SECURITY_ANALYSIS");
        ArrayNode contingencies = ((ObjectNode) duplicate.get("parameters")).putArray("contingencies");
        contingencies.addObject()
                .put("contingencyId", "C-1").put("elementId", "LINE-1").put("elementType", "BRANCH");
        contingencies.addObject()
                .put("contingencyId", "C-1").put("elementId", "LINE-2").put("elementType", "TRANSFORMER");
        assertThatThrownBy(() -> validator.validate(duplicate))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_CONTINGENCY_SET);
                    assertThat(e.getHttpStatus()).isEqualTo(400);
                    assertThat(e.getDetails()).containsEntry("field", "parameters.contingencies[1].contingencyId");
                    assertThat(e.getMessage()).contains("unique");
                });
    }

    // --- PBI-09 N-1 contingencies (1..200, SIM-400-005 semantics / SIM-400-001 schema) ---

    private ObjectNode n1BodyWith(ArrayNodeCustomizer contingenciesCustomizer) {
        properties.setN1Enabled(true);
        ObjectNode body = baseBody();
        body.put("taskType", "N1_SECURITY_ANALYSIS");
        ArrayNode contingencies = ((ObjectNode) body.get("parameters")).putArray("contingencies");
        contingenciesCustomizer.accept(contingencies);
        return body;
    }

    @FunctionalInterface
    private interface ArrayNodeCustomizer {
        void accept(ArrayNode array);
    }

    private static void addContingency(ArrayNode array, String id, String elementId, String elementType) {
        array.addObject()
                .put("contingencyId", id)
                .put("elementId", elementId)
                .put("elementType", elementType);
    }

    private void assertContingencySetRejected(JsonNode body, String expectedField) {
        assertThatThrownBy(() -> validator.validate(body))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_CONTINGENCY_SET);
                    assertThat(e.getSimulationErrorCode().getCode()).isEqualTo("SIM-400-005");
                    assertThat(e.getHttpStatus()).isEqualTo(400);
                    assertThat(e.getDetails()).containsEntry("field", expectedField);
                });
    }

    @Test
    void n1MissingNullNonArrayAndEmptyContingenciesAreInvalidSet() {
        properties.setN1Enabled(true);

        ObjectNode missing = baseBody();
        missing.put("taskType", "N1_SECURITY_ANALYSIS");
        assertContingencySetRejected(missing, "parameters.contingencies");

        ObjectNode explicitNull = baseBody();
        explicitNull.put("taskType", "N1_SECURITY_ANALYSIS");
        ((ObjectNode) explicitNull.get("parameters")).putNull("contingencies");
        assertContingencySetRejected(explicitNull, "parameters.contingencies");

        ObjectNode nonArray = baseBody();
        nonArray.put("taskType", "N1_SECURITY_ANALYSIS");
        ((ObjectNode) nonArray.get("parameters")).put("contingencies", "C-001");
        assertContingencySetRejected(nonArray, "parameters.contingencies");

        ObjectNode notAnObject = n1BodyWith(array -> array.add("C-001"));
        assertContingencySetRejected(notAnObject, "parameters.contingencies[0]");

        ObjectNode empty = n1BodyWith(array -> {
        });
        assertContingencySetRejected(empty, "parameters.contingencies");
    }

    @Test
    void n1ContingencyCountBoundariesAcceptOneTo200AndReject201() {
        for (int count : new int[]{1, 2, 199, 200}) {
            ObjectNode body = n1BodyWith(array -> {
                for (int i = 0; i < count; i++) {
                    addContingency(array, "C-" + i, "LINE-" + i, i % 2 == 0 ? "BRANCH" : "TRANSFORMER");
                }
            });
            ValidatedTaskRequest request = validator.validate(body);
            JsonNode normalized = request.parameters().get("contingencies");
            assertThat(normalized.size()).isEqualTo(count);
            assertThat(normalized.get(0).get("contingencyId").asText()).isEqualTo("C-0");
            assertThat(normalized.get(count - 1).get("elementId").asText()).isEqualTo("LINE-" + (count - 1));
        }

        ObjectNode tooMany = n1BodyWith(array -> {
            for (int i = 0; i < 201; i++) {
                addContingency(array, "C-" + i, "LINE-" + i, "BRANCH");
            }
        });
        assertRejected(tooMany, "parameters.contingencies", "exceeds 200 items");
    }

    @Test
    void n1ContingencyIdLengthBoundariesFollowOneTo64Characters() {
        for (String invalid : new String[]{"", "   ", "c".repeat(65)}) {
            ObjectNode body = n1BodyWith(array -> addContingency(array, invalid, "LINE-1", "BRANCH"));
            assertContingencySetRejected(body, "parameters.contingencies[0].contingencyId");
        }

        for (String valid : new String[]{"C", "c".repeat(64)}) {
            ObjectNode body = n1BodyWith(array -> addContingency(array, valid, "LINE-1", "BRANCH"));
            ValidatedTaskRequest request = validator.validate(body);
            assertThat(request.parameters().get("contingencies").get(0).get("contingencyId").asText())
                    .isEqualTo(valid);
        }
    }

    @Test
    void n1DuplicateContingencyIdCarriesIndexAndIdDetails() {
        ObjectNode duplicate = n1BodyWith(array -> {
            addContingency(array, "C-1", "LINE-1", "BRANCH");
            addContingency(array, "C-2", "LINE-2", "BRANCH");
            addContingency(array, "C-1", "LINE-3", "BRANCH");
        });

        assertThatThrownBy(() -> validator.validate(duplicate))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_CONTINGENCY_SET);
                    assertThat(e.getHttpStatus()).isEqualTo(400);
                    assertThat(e.getDetails())
                            .containsEntry("field", "parameters.contingencies[2].contingencyId")
                            .containsEntry("index", 2)
                            .containsEntry("contingencyId", "C-1");
                    assertThat(e.getMessage()).contains("unique");
                });
    }

    @Test
    void n1ElementTypeMustBeBranchOrTransformer() {
        for (String invalid : new String[]{"BUS", "LINE", "branch", ""}) {
            ObjectNode body = n1BodyWith(array -> addContingency(array, "C-1", "EL-1", invalid));
            assertContingencySetRejected(body, "parameters.contingencies[0].elementType");
        }

        for (String valid : new String[]{"BRANCH", "TRANSFORMER"}) {
            ObjectNode body = n1BodyWith(array -> addContingency(array, "C-1", "EL-1", valid));
            ValidatedTaskRequest request = validator.validate(body);
            assertThat(request.parameters().get("contingencies").get(0).get("elementType").asText())
                    .isEqualTo(valid);
        }
    }

    @Test
    void n1MissingRequiredContingencyFieldsAreSchemaViolations() {
        for (String field : new String[]{"contingencyId", "elementId", "elementType"}) {
            ObjectNode missing = n1BodyWith(array -> {
                ObjectNode item = array.addObject();
                if (!"contingencyId".equals(field)) {
                    item.put("contingencyId", "C-1");
                }
                if (!"elementId".equals(field)) {
                    item.put("elementId", "LINE-1");
                }
                if (!"elementType".equals(field)) {
                    item.put("elementType", "BRANCH");
                }
            });
            assertRejected(missing, "parameters.contingencies[0]." + field, "is required");

            ObjectNode explicitNull = n1BodyWith(array -> {
                ObjectNode item = array.addObject();
                item.put("contingencyId", "contingencyId".equals(field) ? null : "C-1");
                item.put("elementId", "elementId".equals(field) ? null : "LINE-1");
                item.put("elementType", "elementType".equals(field) ? null : "BRANCH");
            });
            assertRejected(explicitNull, "parameters.contingencies[0]." + field, "is required");
        }

        ObjectNode nonTextual = n1BodyWith(array -> {
            ObjectNode item = array.addObject();
            item.put("contingencyId", "C-1");
            item.put("elementId", "LINE-1");
            item.put("elementType", 7);
        });
        assertRejected(nonTextual, "parameters.contingencies[0].elementType", "must be a string");
    }

    @Test
    void n1ContingenciesAreNormalizedAndCompositedWithAdjustments() {
        properties.setN1Enabled(true);
        properties.setAdjustmentsEnabled(true);
        ObjectNode body = baseBody();
        body.put("taskType", "N1_SECURITY_ANALYSIS");
        ObjectNode parameters = (ObjectNode) body.get("parameters");
        parameters.putArray("adjustments").addObject()
                .put("elementType", "LOAD")
                .put("elementId", "LOAD-1")
                .put("targetPMw", 12.5)
                .putNull("targetQMvar");
        ArrayNode contingencies = parameters.putArray("contingencies");
        addContingency(contingencies, "C-001", "LINE-1", "BRANCH");
        addContingency(contingencies, "C-002", "TR-1", "TRANSFORMER");

        ValidatedTaskRequest request = validator.validate(body);

        assertThat(request.taskType()).isEqualTo(SimulationTaskType.N1_SECURITY_ANALYSIS);
        JsonNode normalized = request.parameters();
        assertThat(normalized.has("adjustments")).isTrue();
        assertThat(normalized.get("adjustments")).hasSize(1);
        assertThat(normalized.get("adjustments").get(0).get("elementId").asText()).isEqualTo("LOAD-1");
        JsonNode normalizedContingencies = normalized.get("contingencies");
        assertThat(normalizedContingencies).hasSize(2);
        assertThat(normalizedContingencies.get(0).get("contingencyId").asText()).isEqualTo("C-001");
        assertThat(normalizedContingencies.get(0).get("elementId").asText()).isEqualTo("LINE-1");
        assertThat(normalizedContingencies.get(0).get("elementType").asText()).isEqualTo("BRANCH");
        assertThat(normalizedContingencies.get(1).get("contingencyId").asText()).isEqualTo("C-002");
        assertThat(normalizedContingencies.get(1).get("elementId").asText()).isEqualTo("TR-1");
        assertThat(normalizedContingencies.get(1).get("elementType").asText()).isEqualTo("TRANSFORMER");
        assertThat(normalized.get("mode").asText()).isEqualTo("AC");
    }

    // --- diagram flag is ignored (no 501) ---

    @Test
    void generateDiagramIsIgnoredWhenDiagramFeatureDisabled() {
        ObjectNode body = baseBody();
        ((ObjectNode) body.get("parameters")).put("generateDiagram", true);

        ValidatedTaskRequest disabled = validator.validate(body);
        assertThat(disabled.parameters().get("generateDiagram").asBoolean()).isFalse();

        properties.setDiagramEnabled(true);
        ValidatedTaskRequest enabled = validator.validate(body);
        assertThat(enabled.parameters().get("generateDiagram").asBoolean()).isTrue();
    }

    // --- name & slackBusId ---

    @Test
    void nameMustBeOneTo128NonBlankCharacters() {
        ObjectNode blank = baseBody();
        blank.put("name", "");
        assertRejected(blank, "name", "name must not be blank");

        ObjectNode whitespace = baseBody();
        whitespace.put("name", "   ");
        assertRejected(whitespace, "name", "name must not be blank");

        ObjectNode tooLong = baseBody();
        tooLong.put("name", "n".repeat(129));
        assertRejected(tooLong, "name", "exceeds 128 characters");

        ObjectNode nonText = baseBody();
        nonText.put("name", 42);
        assertRejected(nonText, "name", "name must be a string");

        ObjectNode missing = baseBody();
        missing.remove("name");
        assertRejected(missing, "name", "name is required");

        ObjectNode maxLength = baseBody();
        maxLength.put("name", "n".repeat(128));
        assertThat(validator.validate(maxLength).name()).hasSize(128);

        ObjectNode padded = baseBody();
        padded.put("name", "  Trimmed name  ");
        assertThat(validator.validate(padded).name()).isEqualTo("Trimmed name");
    }

    @Test
    void slackBusIdMustBeNullOrNonBlankString() {
        ObjectNode empty = baseBody();
        ((ObjectNode) empty.get("parameters")).put("slackBusId", "");
        assertRejected(empty, "slackBusId", "slackBusId must not be blank");

        ObjectNode whitespace = baseBody();
        ((ObjectNode) whitespace.get("parameters")).put("slackBusId", "   ");
        assertRejected(whitespace, "slackBusId", "slackBusId must not be blank");

        ObjectNode numeric = baseBody();
        ((ObjectNode) numeric.get("parameters")).put("slackBusId", 12);
        assertRejected(numeric, "slackBusId", "must be a string or null");

        ObjectNode valid = baseBody();
        ((ObjectNode) valid.get("parameters")).put("slackBusId", "BUS-1");
        assertThat(validator.validate(valid).parameters().get("slackBusId").asText()).isEqualTo("BUS-1");
    }

    @Test
    void slackBusIdMustExistInTargetModel() {
        validator.validateSlackBusId("BUS-1", Set.of("BUS-1", "BUS-2"));
        validator.validateSlackBusId(null, Set.of("BUS-1"));
        validator.validateSlackBusId("   ", Set.of("BUS-1"));
        validator.validateSlackBusId("BUS-9", null);
        validator.validateSlackBusId("BUS-9", Set.of());

        assertThatThrownBy(() -> validator.validateSlackBusId("BUS-9", Set.of("BUS-1")))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT);
                    assertThat(e.getHttpStatus()).isEqualTo(400);
                    assertThat(e.getDetails()).containsEntry("field", "slackBusId");
                });
    }

    // --- request envelope guards ---

    @Test
    void extractModelIdValidatesRequiredUuid() {
        assertThat(SimulationParameterValidator.extractModelId(baseBody())).isEqualTo(MODEL_ID);

        assertThatThrownBy(() -> SimulationParameterValidator.extractModelId(null))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT);
                    assertThat(e.getHttpStatus()).isEqualTo(400);
                    assertThat(e.getDetails()).containsEntry("field", "body");
                });

        ObjectNode missing = baseBody();
        missing.remove("modelId");
        assertThatThrownBy(() -> SimulationParameterValidator.extractModelId(missing))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getHttpStatus()).isEqualTo(400);
                    assertThat(e.getDetails()).containsEntry("field", "modelId");
                    assertThat(e.getMessage()).isEqualTo("modelId is required");
                });

        ObjectNode nonTextual = baseBody();
        nonTextual.put("modelId", 7);
        assertThatThrownBy(() -> SimulationParameterValidator.extractModelId(nonTextual))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getHttpStatus()).isEqualTo(400);
                    assertThat(e.getDetails()).containsEntry("field", "modelId");
                });

        ObjectNode malformed = baseBody();
        malformed.put("modelId", "not-a-uuid");
        assertThatThrownBy(() -> SimulationParameterValidator.extractModelId(malformed))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getHttpStatus()).isEqualTo(400);
                    assertThat(e.getDetails()).containsEntry("field", "modelId");
                });
    }

    @Test
    void taskTypeMustBeAFrozenEnumValue() {
        ObjectNode missing = baseBody();
        missing.remove("taskType");
        assertRejected(missing, "taskType", "taskType is required");

        ObjectNode invalid = baseBody();
        invalid.put("taskType", "SHORT_CIRCUIT");
        assertRejected(invalid, "taskType", "taskType is invalid");

        ObjectNode nonText = baseBody();
        nonText.put("taskType", 5);
        assertRejected(nonText, "taskType", "taskType must be an enum value");
    }

    @Test
    void modeIsRequiredAndMustBeAcOrDc() {
        ObjectNode missing = baseBody();
        ((ObjectNode) missing.get("parameters")).remove("mode");
        assertRejected(missing, "mode", "mode is required");

        ObjectNode invalid = baseBody();
        ((ObjectNode) invalid.get("parameters")).put("mode", "XYZ");
        assertRejected(invalid, "mode", "mode is invalid");

        ObjectNode nonText = baseBody();
        ((ObjectNode) nonText.get("parameters")).put("mode", 1);
        assertRejected(nonText, "mode", "mode must be an enum value");

        ObjectNode dc = baseBody();
        ((ObjectNode) dc.get("parameters")).put("mode", "DC");
        assertThat(validator.validate(dc).parameters().get("mode").asText()).isEqualTo("DC");
    }

    @Test
    void parametersObjectIsRequired() {
        ObjectNode missing = baseBody();
        missing.remove("parameters");
        assertRejected(missing, "parameters", "parameters is required");

        ObjectNode notObject = baseBody();
        notObject.putArray("parameters");
        assertRejected(notObject, "parameters", "parameters is required");
    }

    // --- adjustments (enabled) ---

    @Test
    void adjustmentsLengthBoundariesAccept0And200AndReject201() {
        properties.setAdjustmentsEnabled(true);

        ObjectNode empty = baseBody();
        ((ObjectNode) empty.get("parameters")).putArray("adjustments");
        assertThat(validator.validate(empty).parameters().has("adjustments")).isFalse();

        ObjectNode nullAdjustments = baseBody();
        ((ObjectNode) nullAdjustments.get("parameters")).putNull("adjustments");
        assertThat(validator.validate(nullAdjustments).parameters().has("adjustments")).isFalse();

        ObjectNode maxAllowed = baseBody();
        ArrayNode maxArray = ((ObjectNode) maxAllowed.get("parameters")).putArray("adjustments");
        for (int i = 0; i < 200; i++) {
            maxArray.addObject()
                    .put("elementType", i % 2 == 0 ? "LOAD" : "GENERATOR")
                    .put("elementId", "E-" + i)
                    .put("targetPMw", i)
                    .putNull("targetQMvar");
        }
        ValidatedTaskRequest validated = validator.validate(maxAllowed);
        assertThat(validated.parameters().get("adjustments")).hasSize(200);

        ObjectNode tooMany = baseBody();
        ArrayNode tooManyArray = ((ObjectNode) tooMany.get("parameters")).putArray("adjustments");
        for (int i = 0; i < 201; i++) {
            tooManyArray.addObject()
                    .put("elementType", "LOAD")
                    .put("elementId", "E-" + i)
                    .put("targetPMw", i);
        }
        assertRejected(tooMany, "parameters.adjustments", "adjustments exceeds 200 items");
    }

    @Test
    void adjustmentsTargetPMwAcceptsAndRejectsRangeBoundaries() {
        properties.setAdjustmentsEnabled(true);

        for (double value : new double[]{-10000.0, 10000.0}) {
            ObjectNode body = baseBody();
            ((ObjectNode) body.get("parameters")).putArray("adjustments").addObject()
                    .put("elementType", "LOAD").put("elementId", "LOAD-1").put("targetPMw", value);
            ValidatedTaskRequest validated = validator.validate(body);
            assertThat(validated.parameters().get("adjustments").get(0).get("targetPMw").asDouble())
                    .isEqualTo(value);
        }

        for (double value : new double[]{-10000.1, 10000.1}) {
            ObjectNode body = baseBody();
            ((ObjectNode) body.get("parameters")).putArray("adjustments").addObject()
                    .put("elementType", "LOAD").put("elementId", "LOAD-1").put("targetPMw", value);
            assertRejected(body, "adjustments[0].targetPMw", "out of range");
        }
    }

    @Test
    void adjustmentsTargetPMwMustBeFiniteAndTargetQMvarMustBeFiniteOrNull() {
        properties.setAdjustmentsEnabled(true);

        ObjectNode nanP = baseBody();
        ArrayNode nanPItems = ((ObjectNode) nanP.get("parameters")).putArray("adjustments");
        ObjectNode nanPItem = nanPItems.addObject();
        nanPItem.put("elementType", "LOAD");
        nanPItem.put("elementId", "LOAD-1");
        nanPItem.put("targetPMw", Double.NaN);
        assertRejected(nanP, "adjustments[0].targetPMw", "out of range");

        ObjectNode infiniteP = baseBody();
        ((ObjectNode) infiniteP.get("parameters")).putArray("adjustments").addObject()
                .put("elementType", "LOAD").put("elementId", "LOAD-1")
                .put("targetPMw", Double.POSITIVE_INFINITY);
        assertRejected(infiniteP, "adjustments[0].targetPMw", "out of range");

        ObjectNode nonNumericQ = baseBody();
        ((ObjectNode) nonNumericQ.get("parameters")).putArray("adjustments").addObject()
                .put("elementType", "LOAD").put("elementId", "LOAD-1")
                .put("targetPMw", 1.0).put("targetQMvar", "5");
        assertRejected(nonNumericQ, "adjustments[0].targetQMvar", "must be a number or null");

        ObjectNode nanQ = baseBody();
        ArrayNode nanQItems = ((ObjectNode) nanQ.get("parameters")).putArray("adjustments");
        ObjectNode nanQItem = nanQItems.addObject();
        nanQItem.put("elementType", "LOAD");
        nanQItem.put("elementId", "LOAD-1");
        nanQItem.put("targetPMw", 1.0);
        nanQItem.put("targetQMvar", Double.NaN);
        assertRejected(nanQ, "adjustments[0].targetQMvar", "must be finite");
    }

    @Test
    void adjustmentsRequireLoadOrGeneratorEnumAndUniqueNonBlankElementIds() {
        properties.setAdjustmentsEnabled(true);

        ObjectNode badType = baseBody();
        ((ObjectNode) badType.get("parameters")).putArray("adjustments").addObject()
                .put("elementType", "BUS").put("elementId", "LOAD-1").put("targetPMw", 1.0);
        assertRejected(badType, "adjustments[0].elementType", "elementType is invalid");

        ObjectNode missingType = baseBody();
        ((ObjectNode) missingType.get("parameters")).putArray("adjustments").addObject()
                .put("elementId", "LOAD-1").put("targetPMw", 1.0);
        assertRejected(missingType, "adjustments[0].elementType", "elementType is required");

        ObjectNode blankId = baseBody();
        ((ObjectNode) blankId.get("parameters")).putArray("adjustments").addObject()
                .put("elementType", "LOAD").put("elementId", "  ").put("targetPMw", 1.0);
        assertRejected(blankId, "adjustments[0].elementId", "elementId is required");

        ObjectNode duplicate = baseBody();
        ArrayNode items = ((ObjectNode) duplicate.get("parameters")).putArray("adjustments");
        items.addObject().put("elementType", "LOAD").put("elementId", "SAME")
                .put("targetPMw", 1.0);
        items.addObject().put("elementType", "LOAD").put("elementId", "SAME")
                .put("targetPMw", 2.0);
        assertRejected(duplicate, "adjustments[1].elementId", "must be unique");
    }

    @Test
    void adjustmentsAreNormalizedWhenFeatureEnabled() {
        properties.setAdjustmentsEnabled(true);
        ObjectNode body = baseBody();
        ArrayNode adjustments = ((ObjectNode) body.get("parameters")).putArray("adjustments");
        adjustments.addObject()
                .put("elementType", "LOAD")
                .put("elementId", "LOAD-1")
                .put("targetPMw", 12.5)
                .putNull("targetQMvar");
        adjustments.addObject()
                .put("elementType", "GENERATOR")
                .put("elementId", "GEN-1")
                .put("targetPMw", -5.0)
                .put("targetQMvar", 2.0);

        ValidatedTaskRequest request = validator.validate(body);

        JsonNode normalized = request.parameters().get("adjustments");
        assertThat(normalized.size()).isEqualTo(2);
        assertThat(normalized.get(0).get("elementType").asText()).isEqualTo("LOAD");
        assertThat(normalized.get(0).get("elementId").asText()).isEqualTo("LOAD-1");
        assertThat(normalized.get(0).get("targetPMw").asDouble()).isEqualTo(12.5);
        assertThat(normalized.get(0).get("targetQMvar").isNull()).isTrue();
        assertThat(normalized.get(1).get("elementType").asText()).isEqualTo("GENERATOR");
        assertThat(normalized.get(1).get("targetQMvar").asDouble()).isEqualTo(2.0);
    }

    @Test
    void enabledAdjustmentsRejectInvalidItems() {
        properties.setAdjustmentsEnabled(true);

        ObjectNode duplicate = baseBody();
        ArrayNode duplicateArray = ((ObjectNode) duplicate.get("parameters")).putArray("adjustments");
        duplicateArray.addObject()
                .put("elementType", "LOAD").put("elementId", "LOAD-1").put("targetPMw", 1.0);
        duplicateArray.addObject()
                .put("elementType", "GENERATOR").put("elementId", "LOAD-1").put("targetPMw", 1.0);
        assertRejected(duplicate, "adjustments[1].elementId", "must be unique");

        ObjectNode outOfRange = baseBody();
        ((ObjectNode) outOfRange.get("parameters")).putArray("adjustments").addObject()
                .put("elementType", "LOAD").put("elementId", "LOAD-1").put("targetPMw", 10001.0);
        assertRejected(outOfRange, "adjustments[0].targetPMw", "out of range");

        ObjectNode nonArray = baseBody();
        ((ObjectNode) nonArray.get("parameters")).put("adjustments", "not-an-array");
        assertRejected(nonArray, "adjustments", "adjustments must be an array");

        ObjectNode itemNotObject = baseBody();
        ((ObjectNode) itemNotObject.get("parameters")).putArray("adjustments").add("LOAD-1");
        assertRejected(itemNotObject, "adjustments[0]", "adjustment item must be an object");
    }
}
