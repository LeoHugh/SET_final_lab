package com.sconnect.simulation.service;

import com.powsybl.iidm.network.Branch;
import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Component;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.VariantManager;
import com.powsybl.loadflow.LoadFlowResult;
import com.sconnect.simulation.model.SimulationContracts;
import com.sconnect.simulation.model.SimulationContracts.BranchResultDto;
import com.sconnect.simulation.model.SimulationContracts.BusResultDto;
import com.sconnect.simulation.model.SimulationContracts.ContingencyElementType;
import com.sconnect.simulation.model.SimulationContracts.ContingencyOutcome;
import com.sconnect.simulation.model.SimulationContracts.ContingencyResultStatus;
import com.sconnect.simulation.model.SimulationContracts.ContingencySpec;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowMode;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowRequestParameters;
import com.sconnect.simulation.model.SimulationContracts.LoadFlowResultDto;
import com.sconnect.simulation.model.SimulationContracts.NormalizedLoadFlowParameters;
import com.sconnect.simulation.model.SimulationContracts.SecurityAnalysisBaseCase;
import com.sconnect.simulation.model.SimulationContracts.SecurityAnalysisResult;
import com.sconnect.simulation.model.SimulationContracts.SecurityAnalysisSummary;
import com.sconnect.simulation.model.SimulationContracts.SimulationResult;
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskType;
import com.sconnect.simulation.model.SimulationContracts.ViolationDto;
import com.sconnect.simulation.model.SimulationException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * N-1 security analysis solver backed by PowSyBl 7.5.0 + OpenLoadFlow 3.0.2.
 *
 * <p>Receives a {@link Network} that was loaded and parsed exactly once. Operating conditions
 * ({@code loadScale} + {@code adjustments}, frozen order of AC-08-3) are applied once on the base
 * working variant; every contingency then reuses that state through
 * {@link VariantManager#cloneVariant(String, String)}, disconnects the branch terminals in the
 * cloned variant, solves and finally removes the variant and restores the base variant.
 * No model re-parsing and no new {@code Network} happen inside the contingency loop (AC-09-8).</p>
 */
@Service
public class PowSyBlSecurityAnalysisSolver {

    public static final int MAX_CONTINGENCIES = 200;
    public static final int MAX_CONTINGENCY_ID_LENGTH = 64;
    public static final String CONTINGENCY_VARIANT_PREFIX = "N1-C";
    public static final String MODEL_PARSE_METRIC = "simulation.model.parse";

    private final PowSyBlLoadFlowSolver loadFlowSolver;
    private final AtomicLong modelParseCount = new AtomicLong();
    private final Counter modelParseCounter;

    @Autowired
    public PowSyBlSecurityAnalysisSolver(PowSyBlLoadFlowSolver loadFlowSolver,
                                         ObjectProvider<MeterRegistry> meterRegistryProvider) {
        this(loadFlowSolver, meterRegistryProvider.getIfAvailable());
    }

    public PowSyBlSecurityAnalysisSolver(PowSyBlLoadFlowSolver loadFlowSolver) {
        this(loadFlowSolver, (MeterRegistry) null);
    }

    private PowSyBlSecurityAnalysisSolver(PowSyBlLoadFlowSolver loadFlowSolver, MeterRegistry meterRegistry) {
        this.loadFlowSolver = loadFlowSolver == null ? new PowSyBlLoadFlowSolver() : loadFlowSolver;
        this.modelParseCounter = meterRegistry == null
                ? null
                : Counter.builder(MODEL_PARSE_METRIC)
                        .description("Number of grid model parse operations performed by the simulation service")
                        .register(meterRegistry);
    }

    /**
     * Number of model parse operations performed through {@link #loadNetworkOnce}.
     */
    public long modelParseCount() {
        return modelParseCount.get();
    }

    /**
     * Single reading + parsing of the grid model for an N-1 task (AC-09-8). Must be called once.
     */
    public Network loadNetworkOnce(NetworkModelLoader modelLoader, String format, byte[] modelBytes) {
        String effectiveFormat = format == null || format.isBlank()
                ? NetworkModelLoader.FORMAT_XIIDM
                : format;
        recordModelParse();
        return modelLoader.load(effectiveFormat, modelBytes);
    }

    /**
     * Records a single model parse when the caller loads the network itself (orchestrator N-1 path).
     */
    public void recordModelParse() {
        modelParseCount.incrementAndGet();
        if (modelParseCounter != null) {
            modelParseCounter.increment();
        }
    }

    /**
     * Runs the base case load flow and scans every contingency on the already loaded network.
     */
    public SimulationResult solve(Network network,
                                  String taskId,
                                  String modelId,
                                  String modelSha256,
                                  LoadFlowRequestParameters rawParameters) {
        if (network == null) {
            throw new SimulationException("SIM-400-003", "Model has not been loaded", false, "INVALID_MODEL", Map.of());
        }
        NormalizedLoadFlowParameters params = loadFlowSolver.normalizeParameters(rawParameters);
        List<ContingencySpec> contingencies = validateContingencies(network, params.contingencies());

        // Frozen operating conditions (AC-08-3/AC-08-7): scale every load, then override in array order.
        PowSyBlLoadFlowSolver.applyLoadScale(network, params.loadScale());
        PowSyBlLoadFlowSolver.applyAdjustments(network, params.adjustments());
        if (params.slackBusId() != null && network.getBusView().getBus(params.slackBusId()) == null) {
            throw new SimulationException("SIM-400-001",
                    "slackBusId does not exist in the target model",
                    false,
                    "UNKNOWN_ELEMENT",
                    Map.of("field", "slackBusId", "rejectedValue", params.slackBusId()));
        }

        VariantManager variantManager = network.getVariantManager();
        String baseVariantId = variantManager.getWorkingVariantId();

        LoadFlowResult baseLoadFlow = PowSyBlLoadFlowSolver.runLoadFlow(network, params);
        int baseIterations = PowSyBlLoadFlowSolver.resolveIterationCount(baseLoadFlow);
        if (!baseLoadFlow.isFullyConverged()) {
            // AC-09-6: base case non-convergence fails the whole task (no result.json written).
            throw PowSyBlLoadFlowSolver.notConverged(params, baseLoadFlow, baseIterations);
        }
        LoadFlowResultDto loadFlow = PowSyBlLoadFlowSolver.buildLoadFlowResult(network, params, baseLoadFlow, baseIterations);
        List<ViolationDto> baseViolations = PowSyBlLoadFlowSolver.collectViolations(
                loadFlow.buses(), loadFlow.branches(), params,
                PowSyBlLoadFlowSolver.PHASE_BASE_CASE, null);

        List<ViolationDto> allViolations = new ArrayList<>(baseViolations);
        List<ContingencyOutcome> outcomes = new ArrayList<>(contingencies.size());
        Set<String> baseMainBusIds = mainComponentBusIds(network);
        int baseComponentCount = network.getBusView().getConnectedComponents().size();
        Double maxLoadingPercent = maxLoadingPercent(loadFlow.branches());
        Double minVoltagePu = minVoltagePu(loadFlow.buses(), params.mode());
        int convergedCount = 0;
        int nonConvergedCount = 0;
        int islandedCount = 0;
        int skippedCount = 0;

        for (int i = 0; i < contingencies.size(); i++) {
            ContingencySpec spec = contingencies.get(i);
            String contVariant = CONTINGENCY_VARIANT_PREFIX + (i + 1);
            ContingencyOutcome outcome;
            variantManager.cloneVariant(baseVariantId, contVariant);
            try {
                variantManager.setWorkingVariant(contVariant);
                Branch<?> branch = network.getBranch(spec.elementId());
                branch.getTerminal1().disconnect();
                branch.getTerminal2().disconnect();
                if (isIslanded(network, baseMainBusIds, baseComponentCount)) {
                    // AC-09-5: islanded scenario is recorded and the scan continues.
                    outcome = new ContingencyOutcome(
                            spec.contingencyId(),
                            spec.elementType(),
                            spec.elementId(),
                            ContingencyResultStatus.ISLANDED,
                            null,
                            0,
                            List.of(),
                            null,
                            null);
                    islandedCount++;
                } else {
                    LoadFlowResult contingencyLoadFlow = null;
                    try {
                        contingencyLoadFlow = PowSyBlLoadFlowSolver.runLoadFlow(network, params);
                    } catch (RuntimeException e) {
                        // A contingency-scoped solver failure never aborts the remaining scan.
                    }
                    if (contingencyLoadFlow == null || !contingencyLoadFlow.isFullyConverged()) {
                        Integer iterations = contingencyLoadFlow == null
                                ? null
                                : PowSyBlLoadFlowSolver.resolveIterationCount(contingencyLoadFlow);
                        outcome = new ContingencyOutcome(
                                spec.contingencyId(),
                                spec.elementType(),
                                spec.elementId(),
                                ContingencyResultStatus.NON_CONVERGED,
                                iterations,
                                0,
                                List.of(),
                                null,
                                null);
                        nonConvergedCount++;
                    } else {
                        int iterations = PowSyBlLoadFlowSolver.resolveIterationCount(contingencyLoadFlow);
                        List<BusResultDto> buses = PowSyBlLoadFlowSolver.collectBuses(network, params.mode());
                        List<BranchResultDto> branches = PowSyBlLoadFlowSolver.collectBranches(network, params.mode());
                        List<ViolationDto> contingencyViolations = PowSyBlLoadFlowSolver.collectViolations(
                                buses, branches, params,
                                PowSyBlLoadFlowSolver.PHASE_CONTINGENCY, spec.contingencyId());
                        allViolations.addAll(contingencyViolations);
                        List<String> violationIds = contingencyViolations.stream()
                                .map(ViolationDto::violationId)
                                .toList();
                        Double scenarioMaxLoading = maxLoadingPercent(branches);
                        Double scenarioMinVoltage = minVoltagePu(buses, params.mode());
                        if (scenarioMaxLoading != null
                                && (maxLoadingPercent == null || scenarioMaxLoading > maxLoadingPercent)) {
                            maxLoadingPercent = scenarioMaxLoading;
                        }
                        if (scenarioMinVoltage != null
                                && (minVoltagePu == null || scenarioMinVoltage < minVoltagePu)) {
                            minVoltagePu = scenarioMinVoltage;
                        }
                        outcome = new ContingencyOutcome(
                                spec.contingencyId(),
                                spec.elementType(),
                                spec.elementId(),
                                ContingencyResultStatus.CONVERGED,
                                iterations,
                                violationIds.size(),
                                violationIds,
                                scenarioMaxLoading,
                                scenarioMinVoltage);
                        convergedCount++;
                    }
                }
            } finally {
                variantManager.setWorkingVariant(baseVariantId);
                variantManager.removeVariant(contVariant);
            }
            outcomes.add(outcome);
        }

        allViolations.sort(Comparator
                .comparing(ViolationDto::phase)
                .thenComparing(v -> v.contingencyId() == null ? "" : v.contingencyId())
                .thenComparing(ViolationDto::violationId));

        SecurityAnalysisSummary summary = new SecurityAnalysisSummary(
                contingencies.size(),
                convergedCount,
                nonConvergedCount,
                islandedCount,
                skippedCount,
                allViolations.size(),
                maxLoadingPercent,
                params.mode() == LoadFlowMode.DC ? null : minVoltagePu);
        SecurityAnalysisResult securityAnalysis = new SecurityAnalysisResult(
                params.mode(),
                new SecurityAnalysisBaseCase(true, baseIterations),
                summary,
                outcomes);
        return new SimulationResult(
                SimulationContracts.SCHEMA_VERSION,
                taskId,
                SimulationTaskType.N1_SECURITY_ANALYSIS,
                modelId,
                modelSha256,
                Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                PowSyBlLoadFlowSolver.engineMetadata(),
                loadFlow,
                securityAnalysis,
                allViolations,
                null);
    }

    // --- contingency validation (defensive; core rejects invalid requests with SIM-400-005) ---

    private static List<ContingencySpec> validateContingencies(Network network, List<ContingencySpec> raw) {
        if (raw == null || raw.isEmpty()) {
            throw contingencyError("SIM-400-005",
                    "At least one contingency is required",
                    "INVALID_MODEL",
                    Map.of("field", "parameters.contingencies", "expected", "1..200 entries"));
        }
        if (raw.size() > MAX_CONTINGENCIES) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("field", "parameters.contingencies");
            details.put("rejectedValue", String.valueOf(raw.size()));
            details.put("expected", "[1, " + MAX_CONTINGENCIES + "]");
            throw contingencyError("SIM-400-001",
                    "Too many contingencies: " + raw.size() + " exceeds " + MAX_CONTINGENCIES,
                    "INVALID_MODEL",
                    details);
        }
        Set<String> seenIds = new HashSet<>();
        for (int i = 0; i < raw.size(); i++) {
            ContingencySpec spec = raw.get(i);
            if (spec == null) {
                throw contingencyItemError(i, null, "parameters.contingencies[" + i + "]",
                        "a contingency object", "INVALID_MODEL");
            }
            String contingencyId = spec.contingencyId();
            if (contingencyId == null || contingencyId.isBlank()
                    || contingencyId.length() > MAX_CONTINGENCY_ID_LENGTH) {
                throw contingencyItemError(i, contingencyId, "parameters.contingencies[" + i + "].contingencyId",
                        "a non-blank contingencyId of 1.." + MAX_CONTINGENCY_ID_LENGTH + " chars", "INVALID_MODEL");
            }
            if (!seenIds.add(contingencyId)) {
                throw contingencyItemError(i, contingencyId, "parameters.contingencies[" + i + "].contingencyId",
                        "a unique contingencyId within the request", "INVALID_MODEL");
            }
            String elementId = spec.elementId();
            if (elementId == null || elementId.isBlank()) {
                throw contingencyItemError(i, contingencyId, "parameters.contingencies[" + i + "].elementId",
                        "a non-blank elementId", "INVALID_MODEL");
            }
            String elementType = spec.elementType();
            String normalizedType = elementType == null ? "" : elementType.trim().toUpperCase(Locale.ROOT);
            if (!ContingencyElementType.BRANCH.name().equals(normalizedType)
                    && !ContingencyElementType.TRANSFORMER.name().equals(normalizedType)) {
                throw contingencyItemError(i, contingencyId, "parameters.contingencies[" + i + "].elementType",
                        "BRANCH or TRANSFORMER", "INVALID_MODEL");
            }
            Branch<?> branch = network.getBranch(elementId);
            if (branch == null) {
                throw contingencyItemError(i, contingencyId, "parameters.contingencies[" + i + "].elementId",
                        "an existing branch (Line or TwoWindingsTransformer) in the target model",
                        "UNKNOWN_ELEMENT");
            }
        }
        return raw;
    }

    private static SimulationException contingencyItemError(int index,
                                                           String contingencyId,
                                                           String field,
                                                           String expected,
                                                           String reason) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("index", index);
        details.put("contingencyId", contingencyId == null ? "" : contingencyId);
        details.put("field", field);
        details.put("expected", expected);
        return contingencyError("SIM-400-005",
                "Invalid contingency at index " + index + ": " + field + " must be " + expected,
                reason,
                details);
    }

    private static SimulationException contingencyError(String code,
                                                       String message,
                                                       String reason,
                                                       Map<String, Object> details) {
        return new SimulationException(code, message, false, reason, details);
    }

    // --- islanding detection (AC-09-5) ---

    private static Set<String> mainComponentBusIds(Network network) {
        Set<String> ids = new HashSet<>();
        for (Bus bus : network.getBusView().getBuses()) {
            if (bus.isInMainConnectedComponent()) {
                ids.add(bus.getId());
            }
        }
        return ids;
    }

    /**
     * A contingency is islanded when the main connected component lost buses (a new electrical
     * island appeared), when the bus-view connected component count grew, or when a load/generator
     * bus left the main component.
     */
    private static boolean isIslanded(Network network, Set<String> baseMainBusIds, int baseComponentCount) {
        Collection<Component> components = network.getBusView().getConnectedComponents();
        if (components.size() > baseComponentCount) {
            return true;
        }
        Set<String> mainBusIds = mainComponentBusIds(network);
        if (mainBusIds.size() < baseMainBusIds.size()) {
            return true;
        }
        for (String busId : baseMainBusIds) {
            if (!mainBusIds.contains(busId)) {
                return true;
            }
        }
        for (Load load : network.getLoads()) {
            Bus bus = load.getTerminal().getBusView().getBus();
            if (bus != null && !bus.isInMainConnectedComponent()) {
                return true;
            }
        }
        for (Generator generator : network.getGenerators()) {
            Bus bus = generator.getTerminal().getBusView().getBus();
            if (bus != null && !bus.isInMainConnectedComponent()) {
                return true;
            }
        }
        return false;
    }

    // --- scenario metrics ---

    private static Double maxLoadingPercent(List<BranchResultDto> branches) {
        Double max = null;
        for (BranchResultDto branch : branches) {
            double loading = branch.loadingPercent();
            if (Double.isFinite(loading) && (max == null || loading > max)) {
                max = loading;
            }
        }
        return max;
    }

    private static Double minVoltagePu(List<BusResultDto> buses, LoadFlowMode mode) {
        if (mode == LoadFlowMode.DC) {
            return null;
        }
        Double min = null;
        for (BusResultDto bus : buses) {
            Double voltagePu = bus.voltagePu();
            if (voltagePu != null && Double.isFinite(voltagePu) && (min == null || voltagePu < min)) {
                min = voltagePu;
            }
        }
        return min;
    }
}
