package com.sconnect.simulation.service;

import com.powsybl.iidm.network.Branch;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.serde.NetworkSerDe;
import com.sconnect.simulation.model.SimulationContracts.BranchResultDto;
import com.sconnect.simulation.model.SimulationContracts.BusResultDto;
import com.sconnect.simulation.model.SimulationContracts.ContingencyOutcome;
import com.sconnect.simulation.model.SimulationContracts.ContingencyResultStatus;
import com.sconnect.simulation.model.SimulationContracts.ContingencySpec;
import com.sconnect.simulation.model.SimulationContracts.ElementAdjustment;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowMode;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowRequestParameters;
import com.sconnect.simulation.model.SimulationContracts.SecurityAnalysisResult;
import com.sconnect.simulation.model.SimulationContracts.SecurityAnalysisSummary;
import com.sconnect.simulation.model.SimulationContracts.SimulationResult;
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskType;
import com.sconnect.simulation.model.SimulationContracts.ViolationDto;
import com.sconnect.simulation.model.SimulationContracts.ViolationSeverity;
import com.sconnect.simulation.model.SimulationContracts.ViolationType;
import com.sconnect.simulation.model.SimulationContracts.VoltageLimitsDto;
import com.sconnect.simulation.model.SimulationException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class PowSyBlSecurityAnalysisSolverTest {

    private static final String TASK_ID = "2b9c9c33-0d4e-4f7f-9d8e-9c0a1b2c3d4e";
    private static final String MODEL_ID = "7f1d6e2a-3a2b-4c5d-8e9f-0a1b2c3d4e5f";
    private static final Set<String> RADIAL_BRANCHES = Set.of("L9-11-1", "L12-13-1", "L25-26-1");
    private static final String NON_CONVERGING_BRANCH = "L1-2-1";

    private static BuiltInCaseService cases;

    private final PowSyBlSecurityAnalysisSolver solver =
            new PowSyBlSecurityAnalysisSolver(new PowSyBlLoadFlowSolver());

    @BeforeAll
    static void loadCases() {
        cases = new BuiltInCaseService();
    }

    private static BuiltInCaseService.BuiltInCase ieee30Case() {
        return cases.findCase("IEEE_30").orElseThrow();
    }

    private static Network ieee30Network() {
        return NetworkSerDe.read(new ByteArrayInputStream(ieee30Case().xiidmBytes()));
    }

    private static String ieee30Sha() {
        return ieee30Case().descriptor().sha256();
    }

    private static LoadFlowRequestParameters params(String mode,
                                                    int maxIterations,
                                                    double loadScale,
                                                    double minPu,
                                                    double maxPu,
                                                    double branchLimit,
                                                    List<ElementAdjustment> adjustments,
                                                    List<ContingencySpec> contingencies) {
        return new LoadFlowRequestParameters(mode, 1e-6, maxIterations, loadScale, null,
                new VoltageLimitsDto(minPu, maxPu), branchLimit, false, "SLD", adjustments, contingencies);
    }

    private static LoadFlowRequestParameters ac(double minPu,
                                                double maxPu,
                                                double branchLimit,
                                                List<ContingencySpec> contingencies) {
        return params("AC", 30, 1.0, minPu, maxPu, branchLimit, List.of(), contingencies);
    }

    private static List<ContingencySpec> contingenciesFor(Network network, List<String> branchIds) {
        assertThat(branchIds).allSatisfy(id -> assertThat(network.getBranch(id)).isNotNull());
        List<ContingencySpec> contingencies = new ArrayList<>();
        for (int i = 0; i < branchIds.size(); i++) {
            contingencies.add(new ContingencySpec(
                    String.format("C-%03d", i + 1), "BRANCH", branchIds.get(i)));
        }
        return contingencies;
    }

    /**
     * IEEE 30 has 41 branches; the contract's 40-fault set omits the slack-side L1-2-1 branch.
     */
    private static List<ContingencySpec> ieee30FortyContingencies(Network network) {
        List<String> branchIds = network.getBranchStream()
                .map(Branch::getId)
                .filter(id -> !NON_CONVERGING_BRANCH.equals(id))
                .sorted()
                .toList();
        assertThat(branchIds).hasSize(40);
        assertThat(branchIds).containsAll(RADIAL_BRANCHES);
        return contingenciesFor(network, branchIds);
    }

    @Test
    void ieee30FortyContingencyScanMarksRadialIslandedAndKeepsScanning() {
        Network network = ieee30Network();
        List<ContingencySpec> contingencies = ieee30FortyContingencies(network);

        SimulationResult result = solver.solve(network, TASK_ID, MODEL_ID, ieee30Sha(),
                ac(0.9, 1.1, 50.0, contingencies));

        assertThat(result.taskType()).isEqualTo(SimulationTaskType.N1_SECURITY_ANALYSIS);
        assertThat(result.modelId()).isEqualTo(MODEL_ID);
        assertThat(result.modelSha256()).isEqualTo(ieee30Sha());
        assertThat(result.engine().powsyblVersion()).isEqualTo("7.5.0");
        assertThat(result.engine().solverName()).isEqualTo("open-loadflow");
        assertThat(result.engine().solverVersion()).isEqualTo("3.0.2");

        SecurityAnalysisResult securityAnalysis = result.securityAnalysis();
        assertThat(securityAnalysis).isNotNull();
        assertThat(securityAnalysis.mode()).isEqualTo(LoadFlowMode.AC);
        assertThat(securityAnalysis.baseCase().converged()).isTrue();
        assertThat(securityAnalysis.baseCase().iterationCount()).isPositive();

        SecurityAnalysisSummary summary = securityAnalysis.summary();
        assertThat(summary.contingencyCount()).isEqualTo(40);
        assertThat(summary.convergedCount()).isEqualTo(37);
        assertThat(summary.nonConvergedCount()).isZero();
        assertThat(summary.islandedCount()).isEqualTo(3);
        assertThat(summary.skippedCount()).isZero();
        assertThat(summary.convergedCount() + summary.nonConvergedCount()
                + summary.islandedCount() + summary.skippedCount()).isEqualTo(40);
        assertThat(summary.violationCount()).isEqualTo(result.violations().size());
        assertThat(result.violations()).isNotEmpty();

        List<ContingencyOutcome> outcomes = securityAnalysis.contingencies();
        assertThat(outcomes).hasSize(40);
        Set<String> topLevelViolationIds = result.violations().stream()
                .map(ViolationDto::violationId)
                .collect(Collectors.toSet());
        for (int i = 0; i < outcomes.size(); i++) {
            ContingencyOutcome outcome = outcomes.get(i);
            ContingencySpec spec = contingencies.get(i);
            assertThat(outcome.contingencyId()).isEqualTo(spec.contingencyId());
            assertThat(outcome.elementId()).isEqualTo(spec.elementId());
            assertThat(outcome.elementType()).isEqualTo("BRANCH");
            if (RADIAL_BRANCHES.contains(outcome.elementId())) {
                assertThat(outcome.status()).isEqualTo(ContingencyResultStatus.ISLANDED);
                assertThat(outcome.iterationCount()).isNull();
                assertThat(outcome.violationCount()).isZero();
                assertThat(outcome.violationIds()).isEmpty();
                assertThat(outcome.maxLoadingPercent()).isNull();
                assertThat(outcome.minVoltagePu()).isNull();
            } else {
                assertThat(outcome.status()).isEqualTo(ContingencyResultStatus.CONVERGED);
                assertThat(outcome.iterationCount()).isNotNull().isPositive();
                assertThat(outcome.violationCount()).isEqualTo(outcome.violationIds().size());
                assertThat(outcome.violationIds()).allMatch(topLevelViolationIds::contains);
            }
        }

        Comparator<ViolationDto> expectedOrder = Comparator
                .comparing(ViolationDto::phase)
                .thenComparing(v -> v.contingencyId() == null ? "" : v.contingencyId())
                .thenComparing(ViolationDto::violationId);
        assertThat(result.violations()).isSortedAccordingTo(expectedOrder);
        for (ViolationDto violation : result.violations()) {
            String expectedId = violation.phase() + ":"
                    + (violation.contingencyId() == null ? "BASE" : violation.contingencyId()) + ":"
                    + violation.type() + ":" + violation.elementId();
            assertThat(violation.violationId()).isEqualTo(expectedId);
            assertSeverityMatchesSection84(violation);
        }

        double expectedMaxLoading = result.loadFlow().branches().stream()
                .mapToDouble(BranchResultDto::loadingPercent)
                .max()
                .orElseThrow();
        Double expectedMinVoltage = result.loadFlow().buses().stream()
                .map(BusResultDto::voltagePu)
                .filter(Objects::nonNull)
                .min(Double::compareTo)
                .orElse(null);
        for (ContingencyOutcome outcome : outcomes) {
            if (outcome.status() != ContingencyResultStatus.CONVERGED) {
                continue;
            }
            if (outcome.maxLoadingPercent() != null) {
                expectedMaxLoading = Math.max(expectedMaxLoading, outcome.maxLoadingPercent());
            }
            if (outcome.minVoltagePu() != null) {
                expectedMinVoltage = expectedMinVoltage == null
                        ? outcome.minVoltagePu()
                        : Math.min(expectedMinVoltage, outcome.minVoltagePu());
            }
        }
        assertThat(summary.maxLoadingPercent()).isNotNull();
        assertThat(summary.maxLoadingPercent()).isCloseTo(expectedMaxLoading, within(1e-4));
        assertThat(summary.minVoltagePu()).isNotNull();
        assertThat(summary.minVoltagePu()).isCloseTo(expectedMinVoltage, within(1e-4));
    }

    @Test
    void islandedContingencyDoesNotAbortRemainingMixedScan() {
        Network network = ieee30Network();
        List<ContingencySpec> contingencies = contingenciesFor(network,
                List.of("L9-11-1", "L6-7-1", "L10-17-1"));

        SimulationResult result = solver.solve(network, TASK_ID, MODEL_ID, ieee30Sha(),
                ac(0.9, 1.1, 100.0, contingencies));

        List<ContingencyOutcome> outcomes = result.securityAnalysis().contingencies();
        assertThat(outcomes).hasSize(3);
        assertThat(outcomes.get(0).status()).isEqualTo(ContingencyResultStatus.ISLANDED);
        assertThat(outcomes.get(0).iterationCount()).isNull();
        assertThat(outcomes.get(0).violationCount()).isZero();
        assertThat(outcomes.get(0).violationIds()).isEmpty();
        assertThat(outcomes.get(1).status()).isEqualTo(ContingencyResultStatus.CONVERGED);
        assertThat(outcomes.get(2).status()).isEqualTo(ContingencyResultStatus.CONVERGED);
        assertThat(outcomes.get(1).iterationCount()).isNotNull().isPositive();
        assertThat(outcomes.get(2).iterationCount()).isNotNull().isPositive();

        SecurityAnalysisSummary summary = result.securityAnalysis().summary();
        assertThat(summary.contingencyCount()).isEqualTo(3);
        assertThat(summary.convergedCount()).isEqualTo(2);
        assertThat(summary.islandedCount()).isEqualTo(1);
        assertThat(summary.nonConvergedCount()).isZero();
        assertThat(summary.skippedCount()).isZero();
        assertThat(summary.nonConvergedCount() + summary.islandedCount()).isEqualTo(1);
    }

    @Test
    void nonConvergedContingencyReportsNullIterationCountZeroViolationsAndKeepsScanning() {
        // BUG-SIM-0009 / contract §8.3: NON_CONVERGED scenarios must carry iterationCount=null,
        // violationCount=0 and violationIds=[] just like ISLANDED scenarios.
        Network network = ieee30Network();
        List<ContingencySpec> contingencies = contingenciesFor(network,
                List.of(NON_CONVERGING_BRANCH, "L6-7-1"));

        SimulationResult result = solver.solve(network, TASK_ID, MODEL_ID, ieee30Sha(),
                ac(0.9, 1.1, 100.0, contingencies));

        assertThat(result.securityAnalysis().baseCase().converged()).isTrue();
        List<ContingencyOutcome> outcomes = result.securityAnalysis().contingencies();
        assertThat(outcomes).hasSize(2);

        ContingencyOutcome nonConverged = outcomes.get(0);
        assertThat(nonConverged.contingencyId()).isEqualTo("C-001");
        assertThat(nonConverged.elementId()).isEqualTo(NON_CONVERGING_BRANCH);
        assertThat(nonConverged.elementType()).isEqualTo("BRANCH");
        assertThat(nonConverged.status()).isEqualTo(ContingencyResultStatus.NON_CONVERGED);
        assertThat(nonConverged.iterationCount()).isNull();
        assertThat(nonConverged.violationCount()).isZero();
        assertThat(nonConverged.violationIds()).isEmpty();
        assertThat(nonConverged.maxLoadingPercent()).isNull();
        assertThat(nonConverged.minVoltagePu()).isNull();

        ContingencyOutcome converged = outcomes.get(1);
        assertThat(converged.contingencyId()).isEqualTo("C-002");
        assertThat(converged.status()).isEqualTo(ContingencyResultStatus.CONVERGED);
        assertThat(converged.iterationCount()).isNotNull().isPositive();

        SecurityAnalysisSummary summary = result.securityAnalysis().summary();
        assertThat(summary.contingencyCount()).isEqualTo(2);
        assertThat(summary.convergedCount()).isEqualTo(1);
        assertThat(summary.nonConvergedCount()).isEqualTo(1);
        assertThat(summary.islandedCount()).isZero();
        assertThat(summary.skippedCount()).isZero();
        assertThat(summary.convergedCount() + summary.nonConvergedCount()
                + summary.islandedCount() + summary.skippedCount()).isEqualTo(2);
    }

    @Test
    void baseCaseNonConvergenceWithMaxIterationsOneThrowsSim422001() {
        Network network = ieee30Network();
        LoadFlowRequestParameters parameters = params("AC", 1, 1.0, 0.9, 1.1, 100.0,
                List.of(), contingenciesFor(network, List.of("L6-7-1")));

        assertThatThrownBy(() -> solver.solve(network, TASK_ID, MODEL_ID, ieee30Sha(), parameters))
                .isInstanceOf(SimulationException.class)
                .satisfies(e -> {
                    SimulationException se = (SimulationException) e;
                    assertThat(se.getCode()).isEqualTo("SIM-422-001");
                    assertThat(se.getReason()).isEqualTo("MAX_ITERATION_REACHED");
                    assertThat(se.httpStatus()).isEqualTo(422);
                    assertThat(se.isRetryable()).isFalse();
                    assertThat(se.getDetails()).containsEntry("maxIterations", 1);
                });
    }

    @Test
    void dcModeReportsNullMinVoltagePuForSummaryAndEveryContingency() {
        Network network = ieee30Network();
        List<ContingencySpec> contingencies = contingenciesFor(network, List.of("L6-7-1", "L9-11-1"));
        LoadFlowRequestParameters parameters = params("DC", 30, 1.0, 0.9, 1.1, 100.0,
                List.of(), contingencies);

        SimulationResult result = solver.solve(network, TASK_ID, MODEL_ID, ieee30Sha(), parameters);

        assertThat(result.securityAnalysis().mode()).isEqualTo(LoadFlowMode.DC);
        assertThat(result.loadFlow().mode()).isEqualTo(LoadFlowMode.DC);
        assertThat(result.loadFlow().converged()).isTrue();
        assertThat(result.securityAnalysis().baseCase().converged()).isTrue();
        assertThat(result.securityAnalysis().summary().minVoltagePu()).isNull();
        assertThat(result.securityAnalysis().contingencies())
                .allMatch(outcome -> outcome.minVoltagePu() == null);
        assertThat(result.loadFlow().buses()).allMatch(bus -> bus.voltagePu() == null && bus.voltageKv() == null);
        assertThat(result.violations())
                .allMatch(violation -> violation.type() == ViolationType.BRANCH_OVERLOAD);
    }

    @Test
    void adjustmentsApplyToBaseCaseAndContingencyScenarios() {
        List<ContingencySpec> contingencies = contingenciesFor(ieee30Network(), List.of("L6-7-1"));
        SimulationResult baseline = solver.solve(ieee30Network(), TASK_ID, MODEL_ID, ieee30Sha(),
                ac(0.9, 1.1, 100.0, contingencies));

        Network adjustedNetwork = ieee30Network();
        Load targetLoad = adjustedNetwork.getLoad("B5-L");
        assertThat(targetLoad).isNotNull();
        double originalP0 = targetLoad.getP0();
        double delta = 20.0;
        LoadFlowRequestParameters adjustedParameters = params("AC", 30, 1.0, 0.9, 1.1, 100.0,
                List.of(new ElementAdjustment("LOAD", targetLoad.getId(), originalP0 + delta, null)),
                contingencies);

        SimulationResult adjusted = solver.solve(adjustedNetwork, TASK_ID, MODEL_ID, ieee30Sha(),
                adjustedParameters);

        assertThat(adjusted.loadFlow().converged()).isTrue();
        assertThat(adjusted.loadFlow().summary().totalLoadMw())
                .isCloseTo(baseline.loadFlow().summary().totalLoadMw() + delta, within(1e-4));
        assertThat(adjustedNetwork.getLoad("B5-L").getP0()).isCloseTo(originalP0 + delta, within(1e-9));

        double baselineBaseMaxLoading = maxBranchLoading(baseline);
        double adjustedBaseMaxLoading = maxBranchLoading(adjusted);
        assertThat(adjustedBaseMaxLoading).isGreaterThan(baselineBaseMaxLoading);

        ContingencyOutcome baselineOutcome = baseline.securityAnalysis().contingencies().get(0);
        ContingencyOutcome adjustedOutcome = adjusted.securityAnalysis().contingencies().get(0);
        assertThat(adjustedOutcome.status()).isEqualTo(ContingencyResultStatus.CONVERGED);
        assertThat(adjustedOutcome.maxLoadingPercent()).isNotNull();
        assertThat(baselineOutcome.maxLoadingPercent()).isNotNull();
        assertThat(adjustedOutcome.maxLoadingPercent()).isGreaterThan(baselineOutcome.maxLoadingPercent());
        assertThat(adjustedOutcome.minVoltagePu()).isNotNull();
        assertThat(baselineOutcome.minVoltagePu()).isNotNull();
        assertThat(adjustedOutcome.minVoltagePu()).isLessThan(baselineOutcome.minVoltagePu());
    }

    @Test
    void violationSeveritiesCoverCriticalMajorAndMinorTiers() {
        Network network = ieee30Network();
        List<ContingencySpec> contingencies = contingenciesFor(network,
                List.of("L6-7-1", "L9-11-1", "L10-17-1"));

        // Probe run: the lowest accepted branch limit (50%) exposes the full loading range.
        // Loading percents do not depend on branchLoadingLimitPercent, only on the solved flows.
        SimulationResult criticalResult = solver.solve(network, TASK_ID, MODEL_ID, ieee30Sha(),
                ac(0.9, 1.1, 50.0, contingencies));
        double maxLoading = criticalResult.loadFlow().branches().stream()
                .mapToDouble(BranchResultDto::loadingPercent)
                .max()
                .orElseThrow();
        for (ContingencyOutcome outcome : criticalResult.securityAnalysis().contingencies()) {
            if (outcome.maxLoadingPercent() != null) {
                maxLoading = Math.max(maxLoading, outcome.maxLoadingPercent());
            }
        }
        // At 50% limit, excessRatio = (maxLoading - 50) / 50 * 100 >= 20% -> CRITICAL.
        assertThat(maxLoading).isGreaterThan(60.0);

        // Contract §8.4 excessRatio = (value - limit) / limit * 100:
        // maxLoading / 1.10 gives ~10% excess -> MAJOR; maxLoading / 1.025 gives ~2.4% -> MINOR.
        double majorLimit = maxLoading / 1.10;
        double minorLimit = maxLoading / 1.025;
        assertThat(majorLimit).isBetween(50.0, 200.0);
        assertThat(minorLimit).isBetween(50.0, 200.0);

        SimulationResult majorResult = solver.solve(ieee30Network(), TASK_ID, MODEL_ID, ieee30Sha(),
                ac(0.9, 1.1, majorLimit, contingencies));
        SimulationResult minorResult = solver.solve(ieee30Network(), TASK_ID, MODEL_ID, ieee30Sha(),
                ac(0.9, 1.1, minorLimit, contingencies));

        List<SimulationResult> results = List.of(criticalResult, majorResult, minorResult);
        Set<ViolationSeverity> observed = results.stream()
                .flatMap(result -> result.violations().stream())
                .map(ViolationDto::severity)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(ViolationSeverity.class)));
        assertThat(observed).contains(
                ViolationSeverity.CRITICAL,
                ViolationSeverity.MAJOR,
                ViolationSeverity.MINOR);
        assertThat(severitiesOf(criticalResult)).contains(ViolationSeverity.CRITICAL);
        assertThat(severitiesOf(majorResult)).contains(ViolationSeverity.MAJOR);
        assertThat(severitiesOf(minorResult)).contains(ViolationSeverity.MINOR);
        assertThat(results)
                .allSatisfy(result -> assertThat(result.violations())
                        .isNotEmpty()
                        .allSatisfy(this::assertSeverityMatchesSection84));
    }

    private static Set<ViolationSeverity> severitiesOf(SimulationResult result) {
        return result.violations().stream()
                .map(ViolationDto::severity)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(ViolationSeverity.class)));
    }

    private static double maxBranchLoading(SimulationResult result) {
        return result.loadFlow().branches().stream()
                .mapToDouble(BranchResultDto::loadingPercent)
                .max()
                .orElseThrow();
    }

    private void assertSeverityMatchesSection84(ViolationDto violation) {
        switch (violation.type()) {
            case BRANCH_OVERLOAD -> {
                assertThat(violation.severity()).isEqualTo(
                        PowSyBlLoadFlowSolver.branchSeverity(violation.value(), violation.limit()));
            }
            case BUS_UNDER_VOLTAGE -> {
                assertThat(violation.severity()).isEqualTo(
                        PowSyBlLoadFlowSolver.voltageSeverity(violation.limit() - violation.value()));
            }
            case BUS_OVER_VOLTAGE -> {
                assertThat(violation.severity()).isEqualTo(
                        PowSyBlLoadFlowSolver.voltageSeverity(violation.value() - violation.limit()));
            }
        }
    }
}
