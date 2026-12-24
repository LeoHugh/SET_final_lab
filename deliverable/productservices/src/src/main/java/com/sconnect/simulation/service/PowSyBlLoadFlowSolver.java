package com.sconnect.simulation.service;

import com.powsybl.iidm.network.Branch;
import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.LoadingLimits;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.serde.NetworkSerDe;
import com.powsybl.loadflow.LoadFlow;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.loadflow.LoadFlowResult;
import com.powsybl.na.network.SlackBusSelectionMode;
import com.powsybl.openloadflow.OpenLoadFlowParameters;
import com.powsybl.openloadflow.OpenLoadFlowProvider;
import com.sconnect.simulation.model.SimulationContracts;
import com.sconnect.simulation.model.SimulationContracts.BranchResultDto;
import com.sconnect.simulation.model.SimulationContracts.BusResultDto;
import com.sconnect.simulation.model.SimulationContracts.ElementAdjustment;
import com.sconnect.simulation.model.SimulationContracts.EngineMetadata;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowMode;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowRequestParameters;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowResultDto;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowSummary;
import com.sconnect.simulation.model.SimulationContracts.NormalizedLoadFlowParameters;
import com.sconnect.simulation.model.SimulationContracts.SimulationResult;
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskType;
import com.sconnect.simulation.model.SimulationContracts.ViolationDto;
import com.sconnect.simulation.model.SimulationContracts.ViolationSeverity;
import com.sconnect.simulation.model.SimulationContracts.ViolationType;
import com.sconnect.simulation.model.SimulationContracts.VoltageLimitsDto;
import com.sconnect.simulation.model.SimulationException;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Real AC/DC load flow solver backed by PowSyBl 7.5.0 + OpenLoadFlow 3.0.2.
 * No mocking or approximation of the solver core.
 */
@Service
public class PowSyBlLoadFlowSolver {

    public static final String POWSYBL_VERSION = "7.5.0";
    public static final String SOLVER_NAME = "open-loadflow";
    public static final String SOLVER_VERSION = "3.0.2";
    public static final String SERVICE_VERSION = "4.4.4";

    /** Standard rated apparent power base used when the model carries no explicit branch limits (IEEE CDF). */
    public static final double BASE_APPARENT_POWER_MVA = 200.0;

    public static final double DEFAULT_TOLERANCE = 1e-6;
    public static final int DEFAULT_MAX_ITERATIONS = 30;
    public static final double DEFAULT_LOAD_SCALE = 1.0;
    public static final double DEFAULT_MIN_PU = 0.95;
    public static final double DEFAULT_MAX_PU = 1.05;
    public static final double DEFAULT_BRANCH_LOADING_LIMIT_PERCENT = 100.0;

    /** Violation phase values (contract §8.2). */
    public static final String PHASE_BASE_CASE = "BASE_CASE";
    public static final String PHASE_CONTINGENCY = "CONTINGENCY";

    public static EngineMetadata engineMetadata() {
        return new EngineMetadata(
                POWSYBL_VERSION,
                SOLVER_NAME,
                SOLVER_VERSION,
                String.valueOf(Runtime.version().feature()));
    }

    public SimulationResult solve(byte[] xiidmBytes,
                                  String taskId,
                                  String modelId,
                                  String modelSha256,
                                  LoadFlowRequestParameters rawParameters) {
        Network network = readNetwork(xiidmBytes);
        return solve(network, taskId, modelId, modelSha256, rawParameters);
    }

    /**
     * Solves an already loaded IIDM network (XIIDM, IEEE_CDF or MATPOWER).
     * Frozen applied order: first {@code loadScale} over all loads, then {@code adjustments} in array order.
     */
    public SimulationResult solve(Network network,
                                  String taskId,
                                  String modelId,
                                  String modelSha256,
                                  LoadFlowRequestParameters rawParameters) {
        if (network == null) {
            throw new SimulationException("SIM-400-003", "Model has not been loaded", false, "INVALID_MODEL", Map.of());
        }
        NormalizedLoadFlowParameters params = normalizeParameters(rawParameters);
        applyLoadScale(network, params.loadScale());
        applyAdjustments(network, params.adjustments());
        if (params.slackBusId() != null && network.getBusView().getBus(params.slackBusId()) == null) {
            throw new SimulationException("SIM-400-001",
                    "slackBusId does not exist in the target model",
                    false,
                    "UNKNOWN_ELEMENT",
                    Map.of("field", "slackBusId", "rejectedValue", params.slackBusId()));
        }
        LoadFlowResult result = runLoadFlow(network, params);
        int iterationCount = resolveIterationCount(result);
        if (!result.isFullyConverged()) {
            throw notConverged(params, result, iterationCount);
        }
        LoadFlowResultDto loadFlow = buildLoadFlowResult(network, params, result, iterationCount);
        List<ViolationDto> violations = collectViolations(
                loadFlow.buses(), loadFlow.branches(), params, PHASE_BASE_CASE, null);
        return new SimulationResult(
                SimulationContracts.SCHEMA_VERSION,
                taskId,
                SimulationTaskType.LOAD_FLOW,
                modelId,
                modelSha256,
                Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                engineMetadata(),
                loadFlow,
                null,
                violations,
                null);
    }

    public NormalizedLoadFlowParameters normalizeParameters(LoadFlowRequestParameters raw) {
        LoadFlowRequestParameters source = raw == null
                ? new LoadFlowRequestParameters(null, null, null, null, null, null, null, null, null)
                : raw;
        if (source.mode() == null || source.mode().isBlank()) {
            throw invalidParameter("mode", source.mode(), "AC or DC");
        }
        LoadFlowMode mode;
        try {
            mode = LoadFlowMode.valueOf(source.mode().trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw invalidParameter("mode", source.mode(), "AC or DC");
        }
        double tolerance = source.tolerance() == null ? DEFAULT_TOLERANCE : source.tolerance();
        if (!(tolerance >= 1e-9 && tolerance <= 0.01)) {
            throw invalidParameter("tolerance", tolerance, "[1e-9, 0.01]");
        }
        int maxIterations = source.maxIterations() == null ? DEFAULT_MAX_ITERATIONS : source.maxIterations();
        if (maxIterations < 1 || maxIterations > 1000) {
            throw invalidParameter("maxIterations", maxIterations, "[1, 1000]");
        }
        double loadScale = source.loadScale() == null ? DEFAULT_LOAD_SCALE : source.loadScale();
        if (!(loadScale >= 0.1 && loadScale <= 5.0)) {
            throw invalidParameter("loadScale", loadScale, "[0.1, 5.0]");
        }
        VoltageLimitsDto limits = source.voltageLimits() == null
                ? new VoltageLimitsDto(DEFAULT_MIN_PU, DEFAULT_MAX_PU)
                : source.voltageLimits();
        double minPu = limits.minPu() == null ? DEFAULT_MIN_PU : limits.minPu();
        double maxPu = limits.maxPu() == null ? DEFAULT_MAX_PU : limits.maxPu();
        if (!(minPu > 0.0 && minPu < 2.0)) {
            throw invalidParameter("voltageLimits.minPu", minPu, "(0, 2.0)");
        }
        if (!(maxPu > 0.0 && maxPu < 2.0)) {
            throw invalidParameter("voltageLimits.maxPu", maxPu, "(0, 2.0)");
        }
        if (minPu >= maxPu) {
            throw invalidParameter("voltageLimits", Map.of("minPu", minPu, "maxPu", maxPu), "minPu < maxPu");
        }
        double branchLimit = source.branchLoadingLimitPercent() == null
                ? DEFAULT_BRANCH_LOADING_LIMIT_PERCENT
                : source.branchLoadingLimitPercent();
        if (!(branchLimit >= 50.0 && branchLimit <= 200.0)) {
            throw invalidParameter("branchLoadingLimitPercent", branchLimit, "[50.0, 200.0]");
        }
        boolean generateDiagram = source.generateDiagram() != null && source.generateDiagram();
        String diagramType = source.diagramType() == null || source.diagramType().isBlank()
                ? "SLD"
                : source.diagramType();
        String slackBusId = source.slackBusId() == null || source.slackBusId().isBlank()
                ? null
                : source.slackBusId();
        return new NormalizedLoadFlowParameters(
                mode,
                tolerance,
                maxIterations,
                loadScale,
                slackBusId,
                minPu,
                maxPu,
                branchLimit,
                generateDiagram,
                diagramType,
                source.adjustments(),
                source.contingencies());
    }

    private static SimulationException invalidParameter(String field, Object rejected, String expected) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("field", field);
        details.put("rejectedValue", String.valueOf(rejected));
        details.put("expected", expected);
        return new SimulationException("SIM-400-001",
                "Invalid load flow parameter: " + field + " must be " + expected,
                false,
                "INVALID_MODEL",
                details);
    }

    private static Network readNetwork(byte[] xiidmBytes) {
        if (xiidmBytes == null || xiidmBytes.length == 0) {
            throw new SimulationException("SIM-400-003", "Model file is empty", false, "INVALID_MODEL", Map.of());
        }
        try {
            return NetworkSerDe.read(new ByteArrayInputStream(xiidmBytes));
        } catch (Exception e) {
            throw new SimulationException("SIM-400-003", "Model file could not be parsed as XIIDM", false,
                    "INVALID_MODEL", Map.of());
        }
    }

    static void applyLoadScale(Network network, double loadScale) {
        if (loadScale == 1.0) {
            return;
        }
        for (Load load : network.getLoads()) {
            load.setP0(load.getP0() * loadScale);
            load.setQ0(load.getQ0() * loadScale);
        }
    }

    /**
     * Overrides element targets in array order after the global load scaling.
     * {@code targetQMvar == null} keeps the current reactive target (already scaled for loads).
     */
    static void applyAdjustments(Network network, List<ElementAdjustment> adjustments) {
        if (adjustments == null || adjustments.isEmpty()) {
            return;
        }
        Set<String> seenIds = new HashSet<>();
        for (int i = 0; i < adjustments.size(); i++) {
            ElementAdjustment adjustment = adjustments.get(i);
            String elementField = "parameters.adjustments[" + i + "].elementId";
            String typeField = "parameters.adjustments[" + i + "].elementType";
            if (adjustment == null || adjustment.elementId() == null || adjustment.elementId().isBlank()) {
                throw adjustmentError("INVALID_MODEL", elementField,
                        adjustment == null ? null : adjustment.elementId(),
                        "a non-blank elementId");
            }
            if (!seenIds.add(adjustment.elementId())) {
                throw adjustmentError("INVALID_MODEL", elementField, adjustment.elementId(),
                        "a unique elementId within one request");
            }
            if (!(adjustment.targetPMw() >= -10000.0 && adjustment.targetPMw() <= 10000.0)) {
                throw adjustmentError("INVALID_MODEL", "parameters.adjustments[" + i + "].targetPMw",
                        adjustment.targetPMw(), "[-10000, 10000]");
            }
            if ("LOAD".equals(adjustment.elementType())) {
                Load load = network.getLoad(adjustment.elementId());
                if (load == null) {
                    throw unknownAdjustmentElement(elementField, adjustment);
                }
                load.setP0(adjustment.targetPMw());
                if (adjustment.targetQMvar() != null) {
                    load.setQ0(adjustment.targetQMvar());
                }
            } else if ("GENERATOR".equals(adjustment.elementType())) {
                Generator generator = network.getGenerator(adjustment.elementId());
                if (generator == null) {
                    throw unknownAdjustmentElement(elementField, adjustment);
                }
                generator.setTargetP(adjustment.targetPMw());
                if (adjustment.targetQMvar() != null) {
                    generator.setTargetQ(adjustment.targetQMvar());
                }
            } else {
                throw adjustmentError("INVALID_MODEL", typeField, adjustment.elementType(), "LOAD or GENERATOR");
            }
        }
    }

    private static SimulationException unknownAdjustmentElement(String field, ElementAdjustment adjustment) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("field", field);
        details.put("rejectedValue", adjustment.elementId());
        details.put("elementType", adjustment.elementType());
        return new SimulationException("SIM-400-001",
                "Adjustment references an element that does not exist with the declared type",
                false,
                "UNKNOWN_ELEMENT",
                details);
    }

    private static SimulationException adjustmentError(String reason, String field, Object rejected, String expected) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("field", field);
        details.put("rejectedValue", String.valueOf(rejected));
        details.put("expected", expected);
        return new SimulationException("SIM-400-001",
                "Invalid element adjustment: " + field + " must be " + expected,
                false,
                reason,
                details);
    }

    static LoadFlowResult runLoadFlow(Network network, NormalizedLoadFlowParameters params) {
        LoadFlowParameters lfParameters = new LoadFlowParameters();
        lfParameters.setDc(params.mode() == LoadFlowMode.DC);
        OpenLoadFlowParameters olfParameters = OpenLoadFlowParameters.create(lfParameters);
        olfParameters.setMaxNewtonRaphsonIterations(params.maxIterations());
        olfParameters.setMaxOuterLoopIterations(params.maxIterations());
        olfParameters.setNewtonRaphsonConvEpsPerEq(params.tolerance());
        if (params.slackBusId() != null) {
            olfParameters.setSlackBusSelectionMode(SlackBusSelectionMode.NAME);
            olfParameters.setSlackBusId(params.slackBusId());
        }
        try {
            return new LoadFlow.Runner(new OpenLoadFlowProvider()).run(network, lfParameters);
        } catch (SimulationException e) {
            throw e;
        } catch (Exception e) {
            throw new SimulationException("SIM-503-002",
                    "Load flow engine initialization failed",
                    true,
                    "SOLVER_INIT_FAILED",
                    Map.of());
        }
    }

    static int resolveIterationCount(LoadFlowResult result) {
        int iterations = 0;
        for (LoadFlowResult.ComponentResult component : result.getComponentResults()) {
            iterations = Math.max(iterations, component.getIterationCount());
        }
        return iterations;
    }

    static SimulationException notConverged(NormalizedLoadFlowParameters params,
                                                    LoadFlowResult result,
                                                    int iterationCount) {
        boolean iterationLimitReached = result.getComponentResults().stream()
                .anyMatch(c -> c.getStatus() == LoadFlowResult.ComponentResult.Status.MAX_ITERATION_REACHED);
        String reason = iterationLimitReached ? "MAX_ITERATION_REACHED" : "INTERNAL_ERROR";
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("maxIterations", params.maxIterations());
        details.put("tolerance", params.tolerance());
        details.put("iterationCount", iterationCount);
        return new SimulationException("SIM-422-001",
                params.mode() + " load flow did not converge within maxIterations=" + params.maxIterations(),
                false,
                reason,
                details);
    }

    static List<BusResultDto> collectBuses(Network network, LoadFlowMode mode) {
        List<BusResultDto> buses = new ArrayList<>();
        network.getBusView().getBusStream()
                .sorted(Comparator.comparing(Bus::getId))
                .forEach(bus -> {
                    double nominalKv = round6(bus.getVoltageLevel().getNominalV());
                    Double voltageKv = null;
                    Double voltagePu = null;
                    Double angleDeg = Double.isFinite(bus.getAngle()) ? round6(bus.getAngle()) : null;
                    if (mode == LoadFlowMode.AC) {
                        voltageKv = Double.isFinite(bus.getV()) ? round6(bus.getV()) : null;
                        voltagePu = (nominalKv == 0.0 || !Double.isFinite(bus.getV())) ? null : round6(bus.getV() / bus.getVoltageLevel().getNominalV());
                    }
                    buses.add(new BusResultDto(
                            bus.getId(),
                            bus.getNameOrId(),
                            nominalKv,
                            voltageKv,
                            voltagePu,
                            angleDeg));
                });
        return buses;
    }

    static List<BranchResultDto> collectBranches(Network network, LoadFlowMode mode) {
        List<BranchResultDto> result = new ArrayList<>();
        network.getBranchStream()
                .sorted(Comparator.comparing(Branch::getId))
                .forEach(branch -> {
                    Terminal t1 = branch.getTerminal1();
                    Terminal t2 = branch.getTerminal2();
                    double p1 = t1.getP();
                    double q1 = t1.getQ();
                    double p2 = t2.getP();
                    double q2 = t2.getQ();
                    double loadingPercent = round6(loadingPercent(branch, mode, p1, q1, p2, q2));
                    result.add(new BranchResultDto(
                            branch.getId(),
                            branch.getNameOrId(),
                            busId(t1),
                            busId(t2),
                            Double.isFinite(p1) ? round6(p1) : 0.0,
                            Double.isFinite(q1) ? round6(q1) : 0.0,
                            Double.isFinite(p2) ? round6(p2) : 0.0,
                            Double.isFinite(q2) ? round6(q2) : 0.0,
                            loadingPercent));
                });
        return result;
    }

    private static String busId(Terminal terminal) {
        Bus bus = terminal.getBusView().getBus();
        return bus == null ? null : bus.getId();
    }

    /**
     * Frozen loading percent rule:
     * 1) permanent CurrentLimits -> max(|I1|, |I2|) / I_lim * 100;
     * 2) permanent ApparentPowerLimits -> max(S1, S2) / S_lim * 100;
     * 3) no explicit limits (IEEE CDF) -> standard 200 MVA base, AC apparent power / DC active power.
     */
    static double loadingPercent(Branch<?> branch, LoadFlowMode mode, double p1, double q1, double p2, double q2) {
        Double currentLimit = minPermanentLimit(branch.getCurrentLimits1(), branch.getCurrentLimits2());
        if (mode == LoadFlowMode.AC && currentLimit != null) {
            double iMax = Math.max(Math.abs(branch.getTerminal1().getI()), Math.abs(branch.getTerminal2().getI()));
            return iMax / currentLimit * 100.0;
        }
        Double apparentLimit = minPermanentLimit(branch.getApparentPowerLimits1(), branch.getApparentPowerLimits2());
        double s1 = mode == LoadFlowMode.AC ? Math.hypot(p1, q1) : Math.abs(p1);
        double s2 = mode == LoadFlowMode.AC ? Math.hypot(p2, q2) : Math.abs(p2);
        double sMax = Math.max(s1, s2);
        if (apparentLimit != null) {
            return sMax / apparentLimit * 100.0;
        }
        return sMax / BASE_APPARENT_POWER_MVA * 100.0;
    }

    private static Double minPermanentLimit(Optional<? extends LoadingLimits> first,
                                            Optional<? extends LoadingLimits> second) {
        Double min = null;
        for (Optional<? extends LoadingLimits> side : List.of(first, second)) {
            if (side.isPresent()) {
                double limit = side.get().getPermanentLimit();
                if (limit > 0.0 && (min == null || limit < min)) {
                    min = limit;
                }
            }
        }
        return min;
    }

    private static double totalLoadMw(Network network) {
        double total = 0.0;
        for (Load load : network.getLoads()) {
            total += load.getP0();
        }
        return total;
    }

    private static double totalActiveLossMw(List<BranchResultDto> branches) {
        double total = 0.0;
        for (BranchResultDto branch : branches) {
            total += branch.pFromMw() + branch.pToMw();
        }
        return total;
    }

    /**
     * Builds the load flow DTO of an already solved network (base case or plain LOAD_FLOW).
     */
    static LoadFlowResultDto buildLoadFlowResult(Network network,
                                                 NormalizedLoadFlowParameters params,
                                                 LoadFlowResult result,
                                                 int iterationCount) {
        List<BusResultDto> buses = collectBuses(network, params.mode());
        List<BranchResultDto> branches = collectBranches(network, params.mode());
        double totalLoadMw = round6(totalLoadMw(network));
        double totalLossMw = round6(totalActiveLossMw(branches));
        double totalGenerationMw = round6(totalLoadMw + totalLossMw);
        LoadFlowSummary summary = new LoadFlowSummary(
                totalGenerationMw,
                totalLoadMw,
                totalLossMw,
                buses.size(),
                branches.size());
        return new LoadFlowResultDto(
                params.mode(),
                true,
                iterationCount,
                summary,
                buses,
                branches);
    }

    static List<ViolationDto> collectViolations(List<BusResultDto> buses,
                                                List<BranchResultDto> branches,
                                                NormalizedLoadFlowParameters params,
                                                String phase,
                                                String contingencyId) {
        String violationPhase = phase == null ? PHASE_BASE_CASE : phase;
        String idPrefix = violationPhase + ":" + (contingencyId == null ? "BASE" : contingencyId) + ":";
        List<ViolationDto> violations = new ArrayList<>();
        for (BusResultDto bus : buses) {
            Double voltagePu = bus.voltagePu();
            if (voltagePu == null) {
                continue;
            }
            if (voltagePu < params.minPu()) {
                violations.add(new ViolationDto(
                        idPrefix + ViolationType.BUS_UNDER_VOLTAGE + ":" + bus.busId(),
                        violationPhase,
                        contingencyId,
                        ViolationType.BUS_UNDER_VOLTAGE,
                        bus.busId(),
                        bus.name(),
                        voltagePu,
                        params.minPu(),
                        "p.u.",
                        voltageSeverity(params.minPu() - voltagePu)));
            } else if (voltagePu > params.maxPu()) {
                violations.add(new ViolationDto(
                        idPrefix + ViolationType.BUS_OVER_VOLTAGE + ":" + bus.busId(),
                        violationPhase,
                        contingencyId,
                        ViolationType.BUS_OVER_VOLTAGE,
                        bus.busId(),
                        bus.name(),
                        voltagePu,
                        params.maxPu(),
                        "p.u.",
                        voltageSeverity(voltagePu - params.maxPu())));
            }
        }
        for (BranchResultDto branch : branches) {
            double loadingPercent = branch.loadingPercent();
            if (loadingPercent > params.branchLoadingLimitPercent()) {
                violations.add(new ViolationDto(
                        idPrefix + ViolationType.BRANCH_OVERLOAD + ":" + branch.branchId(),
                        violationPhase,
                        contingencyId,
                        ViolationType.BRANCH_OVERLOAD,
                        branch.branchId(),
                        branch.name(),
                        loadingPercent,
                        params.branchLoadingLimitPercent(),
                        "%",
                        branchSeverity(loadingPercent, params.branchLoadingLimitPercent())));
            }
        }
        violations.sort(Comparator
                .comparing(ViolationDto::phase)
                .thenComparing(v -> v.contingencyId() == null ? "" : v.contingencyId())
                .thenComparing(ViolationDto::violationId));
        return violations;
    }

    /**
     * Contract §8.4: excessRatio = (value - limit) / limit * 100%.
     */
    static ViolationSeverity branchSeverity(double value, double limit) {
        double excessRatio = (value - limit) / limit * 100.0;
        if (excessRatio >= 20.0) {
            return ViolationSeverity.CRITICAL;
        }
        if (excessRatio >= 5.0) {
            return ViolationSeverity.MAJOR;
        }
        return ViolationSeverity.MINOR;
    }

    /**
     * Contract §8.4: deviationPu >= 0.05 CRITICAL, >= 0.02 MAJOR, else MINOR.
     */
    static ViolationSeverity voltageSeverity(double deviationPu) {
        if (deviationPu >= 0.05) {
            return ViolationSeverity.CRITICAL;
        }
        if (deviationPu >= 0.02) {
            return ViolationSeverity.MAJOR;
        }
        return ViolationSeverity.MINOR;
    }

    static double round6(double value) {
        return Math.round(value * 1_000_000.0) / 1_000_000.0;
    }
}
