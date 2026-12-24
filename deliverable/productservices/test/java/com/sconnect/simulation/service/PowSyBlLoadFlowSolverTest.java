package com.sconnect.simulation.service;

import com.sconnect.simulation.model.SimulationContracts.BranchResultDto;
import com.sconnect.simulation.model.SimulationContracts.BusResultDto;
import com.sconnect.simulation.model.SimulationContracts.ElementAdjustment;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowMode;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowRequestParameters;
import com.sconnect.simulation.model.SimulationContracts.SimulationResult;
import com.sconnect.simulation.model.SimulationContracts.ViolationDto;
import com.sconnect.simulation.model.SimulationContracts.ViolationSeverity;
import com.sconnect.simulation.model.SimulationContracts.ViolationType;
import com.sconnect.simulation.model.SimulationContracts.VoltageLimitsDto;
import com.sconnect.simulation.model.SimulationException;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.serde.NetworkSerDe;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class PowSyBlLoadFlowSolverTest {

    private static final double TOLERANCE = 1e-4;
    private static final String TASK_ID = "2b9c9c33-0d4e-4f7f-9d8e-9c0a1b2c3d4e";
    private static final String MODEL_ID = "7f1d6e2a-3a2b-4c5d-8e9f-0a1b2c3d4e5f";

    private static BuiltInCaseService cases;
    private final PowSyBlLoadFlowSolver solver = new PowSyBlLoadFlowSolver();

    @BeforeAll
    static void loadCases() {
        cases = new BuiltInCaseService();
    }

    private SimulationResult solve(String caseCode, LoadFlowRequestParameters parameters) {
        BuiltInCaseService.BuiltInCase builtInCase = cases.findCase(caseCode).orElseThrow();
        return solver.solve(builtInCase.xiidmBytes(), TASK_ID, MODEL_ID,
                builtInCase.descriptor().sha256(), parameters);
    }

    private static LoadFlowRequestParameters ac(Double minPu, Double maxPu, Double branchLimit, Double loadScale) {
        return new LoadFlowRequestParameters(
                "AC",
                1e-6,
                30,
                loadScale,
                null,
                new VoltageLimitsDto(minPu, maxPu),
                branchLimit,
                false,
                "SLD");
    }

    @Test
    void acBaselineLossesMatchArchivedIeeeSnapshots() {
        assertAcBaseline("IEEE_14", 14, 20, 259.0, 13.393272, 272.393272);
        assertAcBaseline("IEEE_30", 30, 41, 283.4, 17.551635, 300.951635);
        assertAcBaseline("IEEE_118", 118, 186, null, 132.612554, null);
    }

    private void assertAcBaseline(String caseCode,
                                  int busCount,
                                  int branchCount,
                                  Double expectedLoadMw,
                                  double expectedLossMw,
                                  Double expectedGenerationMw) {
        SimulationResult result = solve(caseCode, ac(0.9, 1.1, 100.0, 1.0));
        assertThat(result.loadFlow().mode()).isEqualTo(LoadFlowMode.AC);
        assertThat(result.loadFlow().converged()).isTrue();
        assertThat(result.loadFlow().summary().busCount()).isEqualTo(busCount);
        assertThat(result.loadFlow().summary().branchCount()).isEqualTo(branchCount);
        assertThat(result.loadFlow().iterationCount()).isPositive().isLessThanOrEqualTo(30);
        assertWithinTol(result.loadFlow().summary().totalLossMw(), expectedLossMw);
        if (expectedLoadMw != null) {
            assertWithinTol(result.loadFlow().summary().totalLoadMw(), expectedLoadMw);
        }
        if (expectedGenerationMw != null) {
            assertWithinTol(result.loadFlow().summary().totalGenerationMw(), expectedGenerationMw);
        }
        assertThat(result.loadFlow().buses()).hasSize(busCount);
        assertThat(result.loadFlow().branches()).hasSize(branchCount);
        assertThat(result.schemaVersion()).isEqualTo("1.0");
        assertThat(result.securityAnalysis()).isNull();
        assertThat(result.diagram()).isNull();
        assertThat(result.engine().powsyblVersion()).isEqualTo("7.5.0");
        assertThat(result.engine().solverName()).isEqualTo("open-loadflow");
        assertThat(result.engine().solverVersion()).isEqualTo("3.0.2");
    }

    private static void assertWithinTol(double actual, double expected) {
        double absDiff = Math.abs(actual - expected);
        double relDiff = expected == 0.0 ? absDiff : absDiff / Math.abs(expected);
        assertThat(absDiff <= TOLERANCE || relDiff <= TOLERANCE)
                .as("actual=%s expected=%s absDiff=%s relDiff=%s", actual, expected, absDiff, relDiff)
                .isTrue();
    }

    @Test
    void acResultsAreSortedAndLoadableByBusAndBranchId() {
        SimulationResult result = solve("IEEE_14", ac(0.9, 1.1, 100.0, 1.0));

        List<String> busIds = result.loadFlow().buses().stream().map(BusResultDto::busId).toList();
        List<String> sortedBusIds = busIds.stream().sorted().toList();
        assertThat(busIds).isEqualTo(sortedBusIds);

        List<String> branchIds = result.loadFlow().branches().stream().map(BranchResultDto::branchId).toList();
        List<String> sortedBranchIds = branchIds.stream().sorted().toList();
        assertThat(branchIds).isEqualTo(sortedBranchIds);

        List<String> violationIds = result.violations().stream().map(ViolationDto::violationId).toList();
        assertThat(violationIds).isEqualTo(violationIds.stream().sorted().toList());

        BusResultDto firstBus = result.loadFlow().buses().get(0);
        assertThat(firstBus.nominalKv()).isNotNull().isPositive();
        assertThat(firstBus.voltageKv()).isNotNull();
        assertThat(firstBus.voltagePu()).isNotNull();
        assertThat(firstBus.angleDeg()).isNotNull();
    }

    @Test
    void dcModeKeepsKeysWithNullVoltagesAndUsesActivePowerBaseLoading() {
        SimulationResult result = solve("IEEE_14", new LoadFlowRequestParameters(
                "DC", 1e-6, 30, 1.0, null, new VoltageLimitsDto(0.9, 1.1), 100.0, false, "SLD"));

        assertThat(result.loadFlow().mode()).isEqualTo(LoadFlowMode.DC);
        assertThat(result.loadFlow().converged()).isTrue();
        assertThat(result.loadFlow().summary().busCount()).isEqualTo(14);
        assertThat(result.loadFlow().summary().branchCount()).isEqualTo(20);
        assertThat(result.loadFlow().summary().totalLoadMw()).isCloseTo(259.0, within(TOLERANCE));

        for (BusResultDto bus : result.loadFlow().buses()) {
            assertThat(bus.voltageKv()).isNull();
            assertThat(bus.voltagePu()).isNull();
            assertThat(bus.angleDeg()).isNotNull();
            assertThat(bus.nominalKv()).isNotNull();
        }
        for (BranchResultDto branch : result.loadFlow().branches()) {
            double expectedLoading = Math.max(Math.abs(branch.pFromMw()), Math.abs(branch.pToMw()))
                    / PowSyBlLoadFlowSolver.BASE_APPARENT_POWER_MVA * 100.0;
            assertThat(branch.loadingPercent()).isCloseTo(expectedLoading, within(1e-3));
        }
        // DC mode carries no voltage values, therefore no voltage violations
        assertThat(result.violations().stream().map(ViolationDto::type))
                .doesNotContain(ViolationType.BUS_UNDER_VOLTAGE, ViolationType.BUS_OVER_VOLTAGE);
    }

    @Test
    void maxIterationsOneFailsWithSim422001AndMaxIterationReached() {
        BuiltInCaseService.BuiltInCase builtInCase = cases.findCase("IEEE_14").orElseThrow();
        LoadFlowRequestParameters parameters = new LoadFlowRequestParameters(
                "AC", 1e-6, 1, 1.0, null, new VoltageLimitsDto(0.9, 1.1), 100.0, false, "SLD");

        assertThatThrownBy(() -> solver.solve(builtInCase.xiidmBytes(), TASK_ID, MODEL_ID,
                builtInCase.descriptor().sha256(), parameters))
                .isInstanceOf(SimulationException.class)
                .satisfies(e -> {
                    SimulationException se = (SimulationException) e;
                    assertThat(se.getCode()).isEqualTo("SIM-422-001");
                    assertThat(se.getReason()).isEqualTo("MAX_ITERATION_REACHED");
                    assertThat(se.httpStatus()).isEqualTo(422);
                    assertThat(se.isRetryable()).isFalse();
                });
    }

    @Test
    void wideVoltageLimitsAndBaseLoadingHaveNoViolationsWhileFiftyPercentTriggersOverload() {
        SimulationResult baseline = solve("IEEE_14", ac(0.9, 1.1, 100.0, 1.0));
        assertThat(baseline.violations()).isEmpty();

        SimulationResult fifty = solve("IEEE_14", ac(0.9, 1.1, 50.0, 1.0));
        assertThat(fifty.violations()).isNotEmpty();
        assertThat(fifty.violations()).allMatch(v -> v.type() == ViolationType.BRANCH_OVERLOAD);
        assertThat(fifty.violations()).allMatch(v -> v.value() > 50.0);
        assertThat(fifty.violations()).allMatch(v -> v.limit() == 50.0);
        assertThat(fifty.violations()).allMatch(v -> v.unit().equals("%"));
        assertThat(fifty.violations()).allMatch(v -> v.phase().equals("BASE_CASE"));
        assertThat(fifty.violations()).allMatch(v -> v.contingencyId() == null);
    }

    @Test
    void loadScaleFifteenProducesBranchOverloadViolations() {
        SimulationResult scaled = solve("IEEE_14", ac(0.9, 1.1, 100.0, 1.5));

        assertThat(scaled.loadFlow().summary().totalLoadMw()).isCloseTo(259.0 * 1.5, within(TOLERANCE));
        assertThat(scaled.violations())
                .filteredOn(v -> v.type() == ViolationType.BRANCH_OVERLOAD)
                .isNotEmpty();
        assertThat(scaled.violations()).allMatch(v -> v.value() > 100.0);
    }

    @Test
    void violationsAreRecomputableFromReportedNumbersAndSeverityFollowsSection84() {
        SimulationResult result = solve("IEEE_14", ac(0.95, 1.05, 50.0, 1.0));

        // every reported loading above the limit yields exactly one BRANCH_OVERLOAD violation and vice versa
        List<String> overloadBranches = result.loadFlow().branches().stream()
                .filter(b -> b.loadingPercent() > 50.0)
                .map(BranchResultDto::branchId)
                .sorted()
                .toList();
        List<String> violationBranches = result.violations().stream()
                .filter(v -> v.type() == ViolationType.BRANCH_OVERLOAD)
                .map(ViolationDto::elementId)
                .sorted()
                .toList();
        assertThat(violationBranches).isEqualTo(overloadBranches);

        // strict per-request voltage-limit comparison (voltagePu is around 1.01..1.09 in IEEE_14)
        List<String> overVoltageBuses = result.loadFlow().buses().stream()
                .filter(b -> b.voltagePu() != null && b.voltagePu() > 1.05)
                .map(BusResultDto::busId)
                .sorted()
                .toList();
        List<String> violationOverBuses = result.violations().stream()
                .filter(v -> v.type() == ViolationType.BUS_OVER_VOLTAGE)
                .map(ViolationDto::elementId)
                .sorted()
                .toList();
        assertThat(violationOverBuses).isEqualTo(overVoltageBuses);
        assertThat(result.violations().stream().filter(v -> v.type() == ViolationType.BUS_UNDER_VOLTAGE)).isEmpty();

        for (ViolationDto violation : result.violations()) {
            switch (violation.type()) {
                case BRANCH_OVERLOAD -> {
                    assertThat(violation.unit()).isEqualTo("%");
                    assertThat(violation.severity()).isEqualTo(
                            PowSyBlLoadFlowSolver.branchSeverity(violation.value(), violation.limit()));
                }
                case BUS_OVER_VOLTAGE -> {
                    assertThat(violation.unit()).isEqualTo("p.u.");
                    assertThat(violation.severity()).isEqualTo(
                            PowSyBlLoadFlowSolver.voltageSeverity(violation.value() - violation.limit()));
                }
                case BUS_UNDER_VOLTAGE -> {
                    assertThat(violation.unit()).isEqualTo("p.u.");
                    assertThat(violation.severity()).isEqualTo(
                            PowSyBlLoadFlowSolver.voltageSeverity(violation.limit() - violation.value()));
                }
            }
        }
        assertThat(result.violations()).isSortedAccordingTo(Comparator.comparing(ViolationDto::violationId));
    }

    @Test
    void severityThresholdsMatchSection84() {
        assertThat(PowSyBlLoadFlowSolver.branchSeverity(120.0, 100.0)).isEqualTo(ViolationSeverity.CRITICAL);
        assertThat(PowSyBlLoadFlowSolver.branchSeverity(119.999, 100.0)).isEqualTo(ViolationSeverity.MAJOR);
        assertThat(PowSyBlLoadFlowSolver.branchSeverity(105.0, 100.0)).isEqualTo(ViolationSeverity.MAJOR);
        assertThat(PowSyBlLoadFlowSolver.branchSeverity(104.999, 100.0)).isEqualTo(ViolationSeverity.MINOR);
        assertThat(PowSyBlLoadFlowSolver.branchSeverity(100.001, 100.0)).isEqualTo(ViolationSeverity.MINOR);

        assertThat(PowSyBlLoadFlowSolver.voltageSeverity(0.05)).isEqualTo(ViolationSeverity.CRITICAL);
        assertThat(PowSyBlLoadFlowSolver.voltageSeverity(0.049)).isEqualTo(ViolationSeverity.MAJOR);
        assertThat(PowSyBlLoadFlowSolver.voltageSeverity(0.02)).isEqualTo(ViolationSeverity.MAJOR);
        assertThat(PowSyBlLoadFlowSolver.voltageSeverity(0.019)).isEqualTo(ViolationSeverity.MINOR);
    }

    @Test
    void parameterNormalizationAppliesContractDefaultsAndRejectsOutOfRangeValues() {
        var normalized = solver.normalizeParameters(new LoadFlowRequestParameters(
                "ac", null, null, null, null, null, null, null, null));
        assertThat(normalized.mode()).isEqualTo(LoadFlowMode.AC);
        assertThat(normalized.tolerance()).isEqualTo(1e-6);
        assertThat(normalized.maxIterations()).isEqualTo(30);
        assertThat(normalized.loadScale()).isEqualTo(1.0);
        assertThat(normalized.minPu()).isEqualTo(0.95);
        assertThat(normalized.maxPu()).isEqualTo(1.05);
        assertThat(normalized.branchLoadingLimitPercent()).isEqualTo(100.0);
        assertThat(normalized.generateDiagram()).isFalse();
        assertThat(normalized.diagramType()).isEqualTo("SLD");

        assertThatThrownBy(() -> solver.normalizeParameters(new LoadFlowRequestParameters(
                "AC", null, 0, null, null, null, null, null, null)))
                .isInstanceOf(SimulationException.class)
                .satisfies(e -> assertThat(((SimulationException) e).getCode()).isEqualTo("SIM-400-001"));
        assertThatThrownBy(() -> solver.normalizeParameters(new LoadFlowRequestParameters(
                "AC", null, null, 6.0, null, null, null, null, null)))
                .isInstanceOf(SimulationException.class);
        assertThatThrownBy(() -> solver.normalizeParameters(new LoadFlowRequestParameters(
                "AC", null, null, null, null, new VoltageLimitsDto(1.05, 0.95), null, null, null)))
                .isInstanceOf(SimulationException.class);
        assertThatThrownBy(() -> solver.normalizeParameters(new LoadFlowRequestParameters(
                "AC", null, null, null, null, null, 49.0, null, null)))
                .isInstanceOf(SimulationException.class);
        assertThatThrownBy(() -> solver.normalizeParameters(new LoadFlowRequestParameters(
                "BOGUS", null, null, null, null, null, null, null, null)))
                .isInstanceOf(SimulationException.class);
    }

    @Test
    void unknownSlackBusIdIsRejectedWithSim400001() {
        BuiltInCaseService.BuiltInCase builtInCase = cases.findCase("IEEE_14").orElseThrow();
        LoadFlowRequestParameters parameters = new LoadFlowRequestParameters(
                "AC", 1e-6, 30, 1.0, "NO-SUCH-BUS", new VoltageLimitsDto(0.9, 1.1), 100.0, false, "SLD");

        assertThatThrownBy(() -> solver.solve(builtInCase.xiidmBytes(), TASK_ID, MODEL_ID,
                builtInCase.descriptor().sha256(), parameters))
                .isInstanceOf(SimulationException.class)
                .satisfies(e -> {
                    SimulationException se = (SimulationException) e;
                    assertThat(se.getCode()).isEqualTo("SIM-400-001");
                    assertThat(se.getReason()).isEqualTo("UNKNOWN_ELEMENT");
                });
    }

    // --- PBI-08: loadScale + adjustments (frozen "scale first, then override in array order") ---

    private static LoadFlowRequestParameters adjusted(String mode,
                                                      double loadScale,
                                                      List<ElementAdjustment> adjustments) {
        return new LoadFlowRequestParameters(mode, 1e-6, 30, loadScale, null,
                new VoltageLimitsDto(0.9, 1.1), 100.0, false, "SLD", adjustments);
    }

    private static Network ieee14Network() {
        BuiltInCaseService.BuiltInCase builtInCase = cases.findCase("IEEE_14").orElseThrow();
        return NetworkSerDe.read(new ByteArrayInputStream(builtInCase.xiidmBytes()));
    }

    private static List<Load> loadsOf(Network network) {
        List<Load> loads = new ArrayList<>();
        network.getLoads().forEach(loads::add);
        return loads;
    }

    private static List<Generator> generatorsOf(Network network) {
        List<Generator> generators = new ArrayList<>();
        network.getGenerators().forEach(generators::add);
        return generators;
    }

    private void assertAdjustmentRejected(String caseCode,
                                          List<ElementAdjustment> adjustments,
                                          String expectedReason,
                                          String expectedField) {
        assertThatThrownBy(() -> {
            BuiltInCaseService.BuiltInCase builtInCase = cases.findCase(caseCode).orElseThrow();
            solver.solve(builtInCase.xiidmBytes(), TASK_ID, MODEL_ID, builtInCase.descriptor().sha256(),
                    adjusted("AC", 1.0, adjustments));
        })
                .isInstanceOf(SimulationException.class)
                .satisfies(e -> {
                    SimulationException se = (SimulationException) e;
                    assertThat(se.getCode()).isEqualTo("SIM-400-001");
                    assertThat(se.isRetryable()).isFalse();
                    assertThat(se.getReason()).isEqualTo(expectedReason);
                    assertThat(se.httpStatus()).isEqualTo(400);
                    assertThat(se.getDetails()).containsEntry("field", expectedField);
                });
    }

    @Test
    void loadScaleIsAppliedBeforeAdjustmentsWhichOverrideInArrayOrder() {
        BuiltInCaseService.BuiltInCase builtInCase = cases.findCase("IEEE_14").orElseThrow();
        Network network = ieee14Network();
        List<Load> loads = loadsOf(network);
        Load overridden = loads.get(0);
        Load untouched = loads.get(1);

        double originalTotalLoad = 0.0;
        for (Load load : loads) {
            originalTotalLoad += load.getP0();
        }
        double overriddenP0 = overridden.getP0();
        double overriddenQ0 = overridden.getQ0();
        double untouchedP0 = untouched.getP0();
        double untouchedQ0 = untouched.getQ0();
        double targetP = overriddenP0 + 15.0;

        SimulationResult result = solver.solve(network, TASK_ID, MODEL_ID, builtInCase.descriptor().sha256(),
                adjusted("AC", 1.5, List.of(new ElementAdjustment("LOAD", overridden.getId(), targetP, null))));

        assertThat(result.loadFlow().converged()).isTrue();
        // 1) loadScale scales every load first
        assertThat(untouched.getP0()).isCloseTo(untouchedP0 * 1.5, within(1e-9));
        assertThat(untouched.getQ0()).isCloseTo(untouchedQ0 * 1.5, within(1e-9));
        // 2) adjustment overrides the scaled active target; targetQMvar=null keeps the scaled reactive target
        assertThat(overridden.getP0()).isCloseTo(targetP, within(1e-9));
        assertThat(overridden.getQ0()).isCloseTo(overriddenQ0 * 1.5, within(1e-9));
        double expectedTotalLoad = (originalTotalLoad - overriddenP0) * 1.5 + targetP;
        assertThat(result.loadFlow().summary().totalLoadMw()).isCloseTo(expectedTotalLoad, within(TOLERANCE));
        assertThat(result.loadFlow().summary().totalLoadMw())
                .isNotCloseTo(originalTotalLoad * 1.5, within(1e-2));
        assertThat(result.loadFlow().summary().totalGenerationMw() - result.loadFlow().summary().totalLoadMw())
                .isCloseTo(result.loadFlow().summary().totalLossMw(), within(TOLERANCE));
    }

    @Test
    void generatorAdjustmentUpdatesTargetPAndTargetQWhileNullTargetQKeepsExistingValue() {
        BuiltInCaseService.BuiltInCase builtInCase = cases.findCase("IEEE_14").orElseThrow();
        Network network = ieee14Network();
        List<Generator> generators = generatorsOf(network);
        Generator adjusted = generators.get(1);
        Generator other = generators.get(2);
        String adjustedId = adjusted.getId();
        double originalTargetP = adjusted.getTargetP();
        double originalTargetQ = adjusted.getTargetQ();
        double originalOtherTargetP = other.getTargetP();

        SimulationResult result = solver.solve(network, TASK_ID, MODEL_ID, builtInCase.descriptor().sha256(),
                adjusted("AC", 1.0, List.of(new ElementAdjustment("GENERATOR", adjustedId, originalTargetP - 10.0, 7.5))));

        assertThat(result.loadFlow().converged()).isTrue();
        assertThat(adjusted.getTargetP()).isCloseTo(originalTargetP - 10.0, within(1e-9));
        assertThat(adjusted.getTargetQ()).isCloseTo(7.5, within(1e-9));
        assertThat(other.getTargetP()).isCloseTo(originalOtherTargetP, within(1e-9));
        assertThat(result.loadFlow().summary().totalLoadMw()).isCloseTo(259.0, within(TOLERANCE));

        // targetQMvar=null: reactive target untouched, only active target overridden
        Network second = ieee14Network();
        List<Generator> secondGenerators = generatorsOf(second);
        Generator nullQTarget = secondGenerators.get(1);
        double qBefore = nullQTarget.getTargetQ();
        double pBefore = nullQTarget.getTargetP();
        solver.solve(second, TASK_ID, MODEL_ID, builtInCase.descriptor().sha256(),
                adjusted("AC", 1.0, List.of(new ElementAdjustment("GENERATOR", nullQTarget.getId(), pBefore - 5.0, null))));
        assertThat(nullQTarget.getTargetP()).isCloseTo(pBefore - 5.0, within(1e-9));
        assertThat(nullQTarget.getTargetQ()).isCloseTo(qBefore, within(1e-9));
    }

    @Test
    void adjustmentsApplyInDcModeAndKeepNullVoltages() {
        BuiltInCaseService.BuiltInCase builtInCase = cases.findCase("IEEE_14").orElseThrow();
        Network network = ieee14Network();
        List<Load> loads = loadsOf(network);
        Load targetLoad = loads.get(0);
        double originalTotal = 0.0;
        for (Load load : loads) {
            originalTotal += load.getP0();
        }
        double delta = 5.0;

        SimulationResult result = solver.solve(network, TASK_ID, MODEL_ID, builtInCase.descriptor().sha256(),
                adjusted("DC", 1.0, List.of(new ElementAdjustment("LOAD", targetLoad.getId(),
                        targetLoad.getP0() + delta, null))));

        assertThat(result.loadFlow().mode()).isEqualTo(LoadFlowMode.DC);
        assertThat(result.loadFlow().converged()).isTrue();
        assertThat(result.loadFlow().summary().totalLoadMw()).isCloseTo(originalTotal + delta, within(TOLERANCE));
        assertThat(result.loadFlow().buses()).allMatch(b -> b.voltageKv() == null && b.voltagePu() == null);
        assertThat(targetLoad.getP0()).isCloseTo(loadsOf(ieee14Network()).get(0).getP0() + delta, within(1e-9));
    }

    @Test
    void invalidAdjustmentsAreRejectedWithSim400001() {
        Network network = ieee14Network();
        String loadId = loadsOf(network).get(0).getId();
        String generatorId = generatorsOf(network).get(0).getId();

        assertAdjustmentRejected("IEEE_14",
                List.of(new ElementAdjustment("LOAD", "NO-SUCH-LOAD", 10.0, null)),
                "UNKNOWN_ELEMENT", "parameters.adjustments[0].elementId");
        assertAdjustmentRejected("IEEE_14",
                List.of(new ElementAdjustment("GENERATOR", loadId, 10.0, null)),
                "UNKNOWN_ELEMENT", "parameters.adjustments[0].elementId");
        assertAdjustmentRejected("IEEE_14",
                List.of(new ElementAdjustment("LOAD", generatorId, 10.0, null)),
                "UNKNOWN_ELEMENT", "parameters.adjustments[0].elementId");
        assertAdjustmentRejected("IEEE_14",
                List.of(new ElementAdjustment("BUS", loadId, 10.0, null)),
                "INVALID_MODEL", "parameters.adjustments[0].elementType");
        assertAdjustmentRejected("IEEE_14",
                List.of(new ElementAdjustment("LOAD", loadId, 10000.1, null)),
                "INVALID_MODEL", "parameters.adjustments[0].targetPMw");
        assertAdjustmentRejected("IEEE_14",
                List.of(new ElementAdjustment("LOAD", "   ", 10.0, null)),
                "INVALID_MODEL", "parameters.adjustments[0].elementId");
        assertAdjustmentRejected("IEEE_14",
                List.of(new ElementAdjustment("LOAD", loadId, 10.0, null),
                        new ElementAdjustment("LOAD", loadId, 20.0, null)),
                "INVALID_MODEL", "parameters.adjustments[1].elementId");
        List<ElementAdjustment> withNullEntry = new ArrayList<>();
        withNullEntry.add(null);
        assertAdjustmentRejected("IEEE_14", withNullEntry, "INVALID_MODEL", "parameters.adjustments[0].elementId");
    }
}
