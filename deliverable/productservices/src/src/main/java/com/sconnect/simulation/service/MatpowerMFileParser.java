package com.sconnect.simulation.service;

import com.powsybl.iidm.network.EnergySource;
import com.powsybl.iidm.network.Line;
import com.powsybl.iidm.network.LineAdder;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkFactory;
import com.powsybl.iidm.network.Substation;
import com.powsybl.iidm.network.TopologyKind;
import com.powsybl.iidm.network.TwoWindingsTransformer;
import com.powsybl.iidm.network.TwoWindingsTransformerAdder;
import com.powsybl.iidm.network.VoltageLevel;
import com.sconnect.simulation.model.SimulationException;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure Java parser for MATPOWER {@code .m} case files.
 * Supports {@code %} comments, {@code ...} line continuations, {@code ;} row separators,
 * {@code mpc.baseMVA}, and the {@code mpc.bus} / {@code mpc.gen} / {@code mpc.branch} matrices.
 * Every malformed input surfaces as {@code SIM-400-003 INVALID_MODEL}.
 */
public final class MatpowerMFileParser {

    public static final double DEFAULT_BASE_MVA = 100.0;
    public static final String SUBSTATION_ID = "S_MATPOWER";

    private static final int BUS_MIN_COLUMNS = 10;
    private static final int GEN_MIN_COLUMNS = 8;
    private static final int BRANCH_MIN_COLUMNS = 9;

    private static final Pattern BASE_MVA = Pattern.compile(
            "mpc\\.baseMVA\\s*=\\s*([-+]?[0-9]*\\.?[0-9]+(?:[eE][-+]?[0-9]+)?)");

    private MatpowerMFileParser() {
    }

    public static Network parse(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw invalid("MATPOWER model file is empty");
        }
        String text = new String(bytes, StandardCharsets.UTF_8);
        String prepared = prepare(text);
        try {
            double baseMva = parseBaseMva(prepared);
            List<double[]> busRows = parseMatrix(prepared, "bus", BUS_MIN_COLUMNS);
            if (busRows == null || busRows.isEmpty()) {
                throw invalid("MATPOWER model has no mpc.bus data");
            }
            List<double[]> genRows = parseMatrix(prepared, "gen", GEN_MIN_COLUMNS);
            List<double[]> branchRows = parseMatrix(prepared, "branch", BRANCH_MIN_COLUMNS);
            Network network = buildNetwork(busRows,
                    genRows == null ? List.of() : genRows,
                    branchRows == null ? List.of() : branchRows,
                    baseMva);
            if (network.getBusView().getBusStream().findAny().isEmpty()) {
                throw invalid("MATPOWER model contains no buses");
            }
            return network;
        } catch (SimulationException e) {
            throw e;
        } catch (RuntimeException e) {
            throw invalid("MATPOWER model could not be converted to IIDM: " + e.getMessage());
        }
    }

    /**
     * Strips {@code %} comments and joins {@code ...} continuations so that the matrices
     * can be tokenized line by line.
     */
    private static String prepare(String text) {
        StringBuilder result = new StringBuilder();
        StringBuilder current = new StringBuilder();
        for (String rawLine : text.split("\\R", -1)) {
            String line = rawLine;
            int comment = line.indexOf('%');
            if (comment >= 0) {
                line = line.substring(0, comment);
            }
            int continuation = line.indexOf("...");
            if (continuation >= 0) {
                current.append(line, 0, continuation);
            } else {
                current.append(line);
                current.append('\n');
                result.append(current);
                current.setLength(0);
            }
        }
        if (current.length() > 0) {
            result.append(current).append('\n');
        }
        return result.toString();
    }

    private static double parseBaseMva(String prepared) {
        Matcher matcher = BASE_MVA.matcher(prepared);
        if (!matcher.find()) {
            return DEFAULT_BASE_MVA;
        }
        double baseMva;
        try {
            baseMva = Double.parseDouble(matcher.group(1));
        } catch (NumberFormatException e) {
            throw invalid("mpc.baseMVA is not numeric");
        }
        if (!(baseMva > 0.0) || !Double.isFinite(baseMva)) {
            throw invalid("mpc.baseMVA must be a positive number");
        }
        return baseMva;
    }

    private static List<double[]> parseMatrix(String prepared, String name, int minColumns) {
        Pattern pattern = Pattern.compile("mpc\\." + name + "\\s*=\\s*\\[(.*?)]", Pattern.DOTALL);
        Matcher matcher = pattern.matcher(prepared);
        if (!matcher.find()) {
            return null;
        }
        String body = matcher.group(1);
        List<double[]> rows = new ArrayList<>();
        for (String chunk : body.split("[;\\r\\n]")) {
            String row = chunk.trim();
            if (row.isEmpty()) {
                continue;
            }
            String[] tokens = row.split("[,\\s]+");
            double[] values = new double[tokens.length];
            for (int i = 0; i < tokens.length; i++) {
                try {
                    values[i] = Double.parseDouble(tokens[i]);
                } catch (NumberFormatException e) {
                    throw invalid("MPC." + name + " contains a non-numeric value: " + tokens[i]);
                }
            }
            if (values.length < minColumns) {
                throw invalid("MPC." + name + " row has fewer than " + minColumns + " columns");
            }
            rows.add(values);
        }
        return rows;
    }

    private static Network buildNetwork(List<double[]> busRows,
                                        List<double[]> genRows,
                                        List<double[]> branchRows,
                                        double baseMva) {
        Network network = NetworkFactory.findDefault().createNetwork("MATPOWER", "MATPOWER");
        // All MATPOWER buses share one substation so that TwoWindingsTransformers can be created
        // between any pair of non-unit-ratio buses (TwoWindingsTransformerAdder only exists on Substation).
        Substation substation = network.newSubstation()
                .setId(SUBSTATION_ID)
                .setName("MATPOWER")
                .add();
        Map<String, BusEntry> buses = new LinkedHashMap<>();
        for (double[] row : busRows) {
            String key = busKey(row[0]);
            if (buses.containsKey(key)) {
                throw invalid("MPC.bus contains a duplicate bus id: " + key);
            }
            double type = row[1];
            double pd = row[2];
            double qd = row[3];
            double gs = row[4];
            double bs = row[5];
            double baseKv = row[9];
            double nominalV = baseKv > 0.0 ? baseKv : 1.0;
            String vlId = "VL" + key;
            String busId = "B" + key;
            substation.newVoltageLevel()
                    .setId(vlId)
                    .setNominalV(nominalV)
                    .setTopologyKind(TopologyKind.BUS_BREAKER)
                    .add();
            VoltageLevel voltageLevel = network.getVoltageLevel(vlId);
            voltageLevel.getBusBreakerView().newBus()
                    .setId(busId)
                    .setName("Bus " + key)
                    .add();
            BusEntry entry = new BusEntry(vlId, busId, nominalV, type);
            buses.put(key, entry);
            if (pd != 0.0 || qd != 0.0) {
                voltageLevel.newLoad()
                        .setId(busId + "-L")
                        .setName("Load " + key)
                        .setBus(busId)
                        .setP0(pd)
                        .setQ0(qd)
                        .add();
            }
            if (gs != 0.0 || bs != 0.0) {
                double vSquared = nominalV * nominalV;
                voltageLevel.newShuntCompensator()
                        .setId(busId + "-SH")
                        .setName("Shunt " + key)
                        .setBus(busId)
                        .newLinearModel()
                        .setGPerSection(gs / vSquared)
                        .setBPerSection(bs / vSquared)
                        .setMaximumSectionCount(1)
                        .add()
                        .setSectionCount(1)
                        .add();
            }
        }
        addGenerators(network, buses, genRows);
        addBranches(substation, network, buses, branchRows, baseMva);
        return network;
    }

    private static void addGenerators(Network network, Map<String, BusEntry> buses, List<double[]> genRows) {
        Map<String, Integer> perBusCount = new LinkedHashMap<>();
        for (double[] row : genRows) {
            String key = busKey(row[0]);
            BusEntry bus = buses.get(key);
            if (bus == null) {
                throw invalid("MPC.gen references an unknown bus: " + key);
            }
            int status = (int) row[7];
            if (status == 0) {
                continue;
            }
            double targetP = row[1];
            double targetQ = row[2];
            double vg = row[5];
            double maxP = row.length >= 9 ? row[8] : 9999.0;
            double minP = row.length >= 10 ? row[9] : -9999.0;
            boolean regulating = (bus.type == 2.0 || bus.type == 3.0) && vg > 0.0;
            // PowSyBl IIDM expects targetV in kV: Vg is per-unit on the bus nominal voltage.
            double targetV = vg > 0.0 ? vg * bus.nominalV : bus.nominalV;
            int sequence = perBusCount.merge(key, 1, Integer::sum);
            String generatorId = sequence == 1 ? bus.busId + "-G" : bus.busId + "-G" + sequence;
            network.getVoltageLevel(bus.vlId).newGenerator()
                    .setId(generatorId)
                    .setName("Generator " + key)
                    .setBus(bus.busId)
                    .setEnergySource(EnergySource.OTHER)
                    .setMinP(minP)
                    .setMaxP(maxP)
                    .setTargetP(targetP)
                    .setTargetQ(targetQ)
                    .setVoltageRegulatorOn(regulating)
                    .setTargetV(targetV)
                    .add();
        }
    }

    private static void addBranches(Substation substation,
                                    Network network,
                                    Map<String, BusEntry> buses,
                                    List<double[]> branchRows,
                                    double baseMva) {
        Map<String, Integer> pairSequence = new LinkedHashMap<>();
        for (double[] row : branchRows) {
            String fromKey = busKey(row[0]);
            String toKey = busKey(row[1]);
            BusEntry from = buses.get(fromKey);
            BusEntry to = buses.get(toKey);
            if (from == null || to == null) {
                throw invalid("MPC.branch references an unknown bus: " + (from == null ? fromKey : toKey));
            }
            double r = row[2];
            double x = row[3];
            double b = row[4];
            double rateA = row[5];
            double ratio = row[8];
            int sequence = pairSequence.merge(fromKey + "-" + toKey, 1, Integer::sum);
            double zBase = from.nominalV * from.nominalV / baseMva;
            double yBase = baseMva / (from.nominalV * from.nominalV);
            if (ratio != 0.0 && ratio != 1.0) {
                // IIDM TwoWindingsTransformer r/x/g/b are expressed on the side 2 (ratedU2) base.
                double ratedU2 = to.nominalV;
                double zBase2 = ratedU2 * ratedU2 / baseMva;
                double yBase2 = baseMva / (ratedU2 * ratedU2);
                String id = "T" + fromKey + "-" + toKey + "-" + sequence;
                TwoWindingsTransformerAdder adder = substation.newTwoWindingsTransformer()
                        .setId(id)
                        .setName("Transformer " + fromKey + "-" + toKey)
                        .setVoltageLevel1(from.vlId)
                        .setBus1(from.busId)
                        .setVoltageLevel2(to.vlId)
                        .setBus2(to.busId)
                        .setR(r * zBase2)
                        .setX(x * zBase2)
                        .setRatedU1(ratio * from.nominalV)
                        .setRatedU2(ratedU2);
                if (b != 0.0) {
                    adder.setB(b * yBase2);
                }
                TwoWindingsTransformer transformer = adder.add();
                if (rateA > 0.0) {
                    transformer.newApparentPowerLimits1().setPermanentLimit(rateA).add();
                    transformer.newApparentPowerLimits2().setPermanentLimit(rateA).add();
                }
            } else {
                String id = "L" + fromKey + "-" + toKey + "-" + sequence;
                LineAdder adder = network.newLine()
                        .setId(id)
                        .setName("Line " + fromKey + "-" + toKey)
                        .setVoltageLevel1(from.vlId)
                        .setBus1(from.busId)
                        .setVoltageLevel2(to.vlId)
                        .setBus2(to.busId)
                        .setR(r * zBase)
                        .setX(x * zBase)
                        .setB1(b * yBase / 2.0)
                        .setB2(b * yBase / 2.0)
                        .setG1(0.0)
                        .setG2(0.0);
                Line line = adder.add();
                if (rateA > 0.0) {
                    line.newApparentPowerLimits1().setPermanentLimit(rateA).add();
                    line.newApparentPowerLimits2().setPermanentLimit(rateA).add();
                }
            }
        }
    }

    static String busKey(double value) {
        if (!Double.isFinite(value)) {
            throw invalid("MPC bus identifier is not finite");
        }
        if (value == Math.rint(value) && Math.abs(value) < 1e15) {
            return Long.toString((long) value);
        }
        return String.format(Locale.ROOT, "%.6f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private static SimulationException invalid(String message) {
        return new SimulationException("SIM-400-003", message, false, "INVALID_MODEL", Map.of());
    }

    private record BusEntry(String vlId, String busId, double nominalV, double type) {
    }
}
