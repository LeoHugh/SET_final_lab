package com.sconnect.simulation.service;

import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Line;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.ShuntCompensator;
import com.powsybl.iidm.network.TwoWindingsTransformer;
import com.sconnect.simulation.model.SimulationException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class MatpowerMFileParserTest {

    private static final String CASE_3BUS = """
            function mpc = case3
            % three bus test case with one off-nominal transformer
            mpc.version = '2';
            mpc.baseMVA = 100;
            mpc.bus = [
                1 3 0  0  0 0 1 1 0 230 1 1.1 0.9;
                2 1 20 10 0 0 1 1 0 230 1 1.1 0.9;
                3 2 0  0  0 5 1 1 0 115 1 1.1 0.9;
            ];
            mpc.gen = [
                1 30 0 100 -100 1.00 100 1 100 0;
                3 10 0 100 -100 1.02 100 1 50  0;
            ];
            mpc.branch = [
                1 2 0.01 0.10 0.02 100 100 100 0    0 1 -360 360;
                1 3 0.00 0.05 0.00 100 100 100 0.95 0 1 -360 360;
            ];
            """;

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static void assertInvalid(String body) {
        assertThatThrownBy(() -> MatpowerMFileParser.parse(utf8(body)))
                .isInstanceOf(SimulationException.class)
                .satisfies(e -> {
                    SimulationException se = (SimulationException) e;
                    assertThat(se.getCode()).isEqualTo("SIM-400-003");
                    assertThat(se.getReason()).isEqualTo("INVALID_MODEL");
                    assertThat(se.isRetryable()).isFalse();
                    assertThat(se.httpStatus()).isEqualTo(400);
                });
    }

    @Test
    void parsesBusesGeneratorsLoadsShuntAndTransformerIntoOneSharedSubstation() {
        Network network = MatpowerMFileParser.parse(utf8(CASE_3BUS));

        assertThat(network.getBusView().getBusStream().count()).isEqualTo(3);
        assertThat(network.getSubstationCount()).isEqualTo(1);
        assertThat(network.getSubstation(MatpowerMFileParser.SUBSTATION_ID)).isNotNull();
        assertThat(network.getVoltageLevelCount()).isEqualTo(3);
        network.getVoltageLevels().forEach(vl ->
                assertThat(vl.getSubstation().orElseThrow().getId()).isEqualTo(MatpowerMFileParser.SUBSTATION_ID));

        assertThat(network.getGeneratorCount()).isEqualTo(2);
        assertThat(network.getLoadCount()).isEqualTo(1);
        assertThat(network.getShuntCompensatorCount()).isEqualTo(1);
        assertThat(network.getLineCount()).isEqualTo(1);
        assertThat(network.getTwoWindingsTransformerCount()).isEqualTo(1);
        assertThat(network.getBranchCount()).isEqualTo(2);

        Load load = network.getLoad("B2-L");
        assertThat(load).isNotNull();
        assertThat(load.getP0()).isCloseTo(20.0, within(1e-9));
        assertThat(load.getQ0()).isCloseTo(10.0, within(1e-9));

        ShuntCompensator shunt = network.getShuntCompensator("B3-SH");
        assertThat(shunt).isNotNull();
        assertThat(shunt.getSectionCount()).isEqualTo(1);
        assertThat(shunt.getB()).isCloseTo(5.0 / (115.0 * 115.0), within(1e-12));

        // Non-unit ratio branch becomes a TwoWindingsTransformer owned by the shared substation.
        TwoWindingsTransformer transformer = network.getTwoWindingsTransformer("T1-3-1");
        assertThat(transformer).isNotNull();
        assertThat(transformer.getSubstation()).isPresent();
        assertThat(transformer.getSubstation().orElseThrow().getId()).isEqualTo(MatpowerMFileParser.SUBSTATION_ID);
        assertThat(transformer.getRatedU1()).isCloseTo(0.95 * 230.0, within(1e-9));
        assertThat(transformer.getRatedU2()).isCloseTo(115.0, within(1e-9));
        // IIDM r/x are on the side 2 (ratedU2 = 115 kV) base.
        double zBase2 = 115.0 * 115.0 / 100.0;
        assertThat(transformer.getX()).isCloseTo(0.05 * zBase2, within(1e-9));
        assertThat(transformer.getR()).isCloseTo(0.0, within(1e-9));
        assertThat(transformer.getTerminal1().getBusBreakerView().getBus().getId()).isEqualTo("B1");
        assertThat(transformer.getTerminal2().getBusBreakerView().getBus().getId()).isEqualTo("B3");

        double zBase = 230.0 * 230.0 / 100.0;
        Line line = network.getLine("L1-2-1");
        assertThat(line).isNotNull();
        assertThat(line.getR()).isCloseTo(0.01 * zBase, within(1e-9));
        assertThat(line.getX()).isCloseTo(0.10 * zBase, within(1e-9));
        assertThat(line.getB1()).isCloseTo(0.02 * (100.0 / (230.0 * 230.0)) / 2.0, within(1e-12));
        assertThat(line.getB2()).isCloseTo(line.getB1(), within(1e-15));
        assertThat(line.getTerminal1().isConnected()).isTrue();
    }

    @Test
    void slackAndPvBusesRegulateWhileLoadBusDoesNot() {
        Network network = MatpowerMFileParser.parse(utf8(CASE_3BUS));

        Generator slack = network.getGenerator("B1-G");
        Generator pv = network.getGenerator("B3-G");
        assertThat(slack).isNotNull();
        assertThat(pv).isNotNull();
        assertThat(slack.isVoltageRegulatorOn()).isTrue();
        assertThat(slack.getTargetV()).isCloseTo(1.0 * 230.0, within(1e-9));
        assertThat(slack.getTargetP()).isCloseTo(30.0, within(1e-9));
        assertThat(slack.getMaxP()).isCloseTo(100.0, within(1e-9));
        assertThat(slack.getMinP()).isCloseTo(0.0, within(1e-9));
        assertThat(pv.isVoltageRegulatorOn()).isTrue();
        assertThat(pv.getTargetV()).isCloseTo(1.02 * 115.0, within(1e-9));
        assertThat(pv.getTargetP()).isCloseTo(10.0, within(1e-9));
    }

    @Test
    void handlesCommentsContinuationsDefaultBaseMvaAndSkipsOfflineGenerators() {
        String body = """
                % leading comment
                mpc.bus = [
                  1 3 0 0 0 0 1 1 0 138 1 1.1 0.9; ... % continuation line
                  2 1 10 5 0 0 1 1 0 138 1 1.1 0.9
                ];
                mpc.gen = [
                  1 20 0 100 -100 1.0 100 1 100 0;
                  2 5  0 100 -100 1.0 100 0 50  0;
                ];
                mpc.branch = [
                  1 2 0.02 0.2 0.0 0 0 0 0 0 1 -360 360
                ];
                """;

        Network network = MatpowerMFileParser.parse(utf8(body));

        assertThat(network.getBusView().getBusStream().count()).isEqualTo(2);
        // status=0 generator rows are ignored
        assertThat(network.getGeneratorCount()).isEqualTo(1);
        double zBase = 138.0 * 138.0 / MatpowerMFileParser.DEFAULT_BASE_MVA;
        assertThat(network.getLine("L1-2-1").getX()).isCloseTo(0.2 * zBase, within(1e-9));
        // bus type 1 has no regulating generator, but the generator row still carries Vg in p.u. (138 kV)
        Generator generator = network.getGenerator("B1-G");
        assertThat(generator.isVoltageRegulatorOn()).isTrue();
    }

    @Test
    void nonUnitRatioKeepsDistinctVoltageLevelsAndDefaultTargetV() {
        String body = """
                mpc.baseMVA = 50;
                mpc.bus = [
                  1 1 0 0 0 0 1 1 0 0 1 1.1 0.9;
                  2 1 0 0 0 0 1 1 0 0 1 1.1 0.9;
                ];
                mpc.gen = [
                  1 10 0 100 -100 0.0 100 1 100 0;
                ];
                mpc.branch = [
                  1 2 0.0 0.1 0.0 0 0 0 1.1 0 1 -360 360
                ];
                """;

        Network network = MatpowerMFileParser.parse(utf8(body));

        // bus baseKV = 0 falls back to nominal 1.0 kV
        assertThat(network.getVoltageLevel("VL1").getNominalV()).isCloseTo(1.0, within(1e-9));
        TwoWindingsTransformer transformer = network.getTwoWindingsTransformer("T1-2-1");
        assertThat(transformer).isNotNull();
        assertThat(transformer.getRatedU1()).isCloseTo(1.1, within(1e-9));
        assertThat(transformer.getRatedU2()).isCloseTo(1.0, within(1e-9));
        assertThat(transformer.getX()).isCloseTo(0.1 * (1.0 * 1.0 / 50.0), within(1e-9));
        Generator generator = network.getGenerator("B1-G");
        assertThat(generator.isVoltageRegulatorOn()).isFalse();
        assertThat(generator.getTargetV()).isCloseTo(1.0, within(1e-9));
    }

    @Test
    void branchRatingAddsPermanentApparentPowerLimitsOnLinesAndTransformers() {
        Network network = MatpowerMFileParser.parse(utf8(CASE_3BUS));

        Line line = network.getLine("L1-2-1");
        assertThat(line.getApparentPowerLimits1().isPresent()).isTrue();
        assertThat(line.getApparentPowerLimits1().orElseThrow().getPermanentLimit()).isCloseTo(100.0, within(1e-9));
        TwoWindingsTransformer transformer = network.getTwoWindingsTransformer("T1-3-1");
        assertThat(transformer.getApparentPowerLimits1().isPresent()).isTrue();
        assertThat(transformer.getApparentPowerLimits2().orElseThrow().getPermanentLimit()).isCloseTo(100.0, within(1e-9));
    }

    @Test
    void busKeyFormatsIntegralAndFractionalIdentifiers() {
        assertThat(MatpowerMFileParser.busKey(14.0)).isEqualTo("14");
        assertThat(MatpowerMFileParser.busKey(1.5)).isEqualTo("1.5");
        assertThat(MatpowerMFileParser.busKey(-3.25)).isEqualTo("-3.25");
        assertThatThrownBy(() -> MatpowerMFileParser.busKey(Double.NaN))
                .isInstanceOf(SimulationException.class);
    }

    @Test
    void emptyOrNullInputIsRejected() {
        assertThatThrownBy(() -> MatpowerMFileParser.parse(new byte[0]))
                .isInstanceOf(SimulationException.class)
                .satisfies(e -> assertThat(((SimulationException) e).getCode()).isEqualTo("SIM-400-003"));
        assertThatThrownBy(() -> MatpowerMFileParser.parse(null))
                .isInstanceOf(SimulationException.class)
                .satisfies(e -> assertThat(((SimulationException) e).getCode()).isEqualTo("SIM-400-003"));
    }

    @Test
    void missingOrEmptyBusMatrixIsRejected() {
        assertInvalid("mpc.baseMVA = 100;");
        assertInvalid("mpc.baseMVA = 100; mpc.bus = [];");
    }

    @Test
    void malformedRowsAndValuesAreRejected() {
        assertInvalid("""
                mpc.bus = [
                  1 3 0 0 0 0 1 1 0 230 1 1.1 0.9;
                  1 1 10 5 0 0 1 1 0 230 1 1.1 0.9;
                ];
                """);
        assertInvalid("""
                mpc.bus = [
                  1 3 0 0 0 0 1 1 0 230;
                ];
                """);
        assertInvalid("""
                mpc.bus = [
                  1 3 0 0 zero 0 1 1 0 230 1 1.1 0.9;
                ];
                """);
        assertInvalid("""
                mpc.baseMVA = 0;
                mpc.bus = [
                  1 3 0 0 0 0 1 1 0 230 1 1.1 0.9;
                ];
                """);
        assertInvalid("""
                mpc.bus = [
                  1 3 0 0 0 0 1 1 0 230 1 1.1 0.9;
                ];
                mpc.gen = [
                  5 10 0 100 -100 1.0 100 1 100 0;
                ];
                """);
        assertInvalid("""
                mpc.bus = [
                  1 3 0 0 0 0 1 1 0 230 1 1.1 0.9;
                ];
                mpc.branch = [
                  1 9 0.01 0.1 0.02 100 100 100 0 0 1 -360 360;
                ];
                """);
        assertInvalid("""
                mpc.bus = [
                  1 3 0 0 0 0 1 1 0 230 1 1.1 0.9;
                ];
                mpc.gen = [
                  1 10 0 100 -100 1.0;
                ];
                """);
    }
}
