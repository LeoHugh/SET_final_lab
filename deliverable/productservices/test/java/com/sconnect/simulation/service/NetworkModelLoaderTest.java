package com.sconnect.simulation.service;

import com.powsybl.iidm.network.Network;
import com.sconnect.simulation.model.SimulationException;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NetworkModelLoaderTest {

    private static final String MATPOWER_CASE = """
            mpc.baseMVA = 100;
            mpc.bus = [
              1 3 0 0 0 0 1 1 0 230 1 1.1 0.9;
              2 1 20 10 0 0 1 1 0 230 1 1.1 0.9;
            ];
            mpc.gen = [
              1 30 0 100 -100 1.0 100 1 100 0;
            ];
            mpc.branch = [
              1 2 0.01 0.1 0.02 100 100 100 0 0 1 -360 360;
            ];
            """;

    private final NetworkModelLoader loader = new NetworkModelLoader();

    private static byte[] ieee14Xiidm() {
        return new BuiltInCaseService().findCase("IEEE_14").orElseThrow().xiidmBytes();
    }

    private static byte[] ieee14Cdf() {
        try (InputStream in = NetworkModelLoaderTest.class.getResourceAsStream("/ieee/ieee14cdf.txt")) {
            assertThat(in).as("bundled IEEE 14 CDF resource").isNotNull();
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static void assertInvalidModel(NetworkModelLoader loader, String format, byte[] bytes) {
        assertThatThrownBy(() -> loader.load(format, bytes))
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
    void loadsXiidmNetwork() {
        Network network = loader.load("XIIDM", ieee14Xiidm());

        assertThat(network.getBusView().getBusStream().count()).isEqualTo(14);
        assertThat(network.getBranchCount()).isEqualTo(20);
        assertThat(network.getGeneratorCount()).isEqualTo(5);
    }

    @Test
    void loadsIeeeCdfNetwork() {
        Network network = loader.load("IEEE_CDF", ieee14Cdf());

        assertThat(network.getBusView().getBusStream().count()).isEqualTo(14);
        assertThat(network.getBranchCount()).isEqualTo(20);
        assertThat(network.getGeneratorCount()).isEqualTo(5);
    }

    @Test
    void loadsMatpowerNetwork() {
        Network network = loader.load("matpower", utf8(MATPOWER_CASE));

        assertThat(network.getBusView().getBusStream().count()).isEqualTo(2);
        assertThat(network.getBranchCount()).isEqualTo(1);
        assertThat(network.getGeneratorCount()).isEqualTo(1);
    }

    @Test
    void normalizeFormatTrimsUppercasesAndRejectsBlank() {
        assertThat(NetworkModelLoader.normalizeFormat(" xiidm ")).isEqualTo("XIIDM");
        assertThat(NetworkModelLoader.normalizeFormat("Matpower")).isEqualTo("MATPOWER");
        assertThatThrownBy(() -> NetworkModelLoader.normalizeFormat(null))
                .isInstanceOf(SimulationException.class);
        assertThatThrownBy(() -> NetworkModelLoader.normalizeFormat("   "))
                .isInstanceOf(SimulationException.class);
    }

    @Test
    void forgedXmlConstructsAreRejectedBeforeParsing() {
        String doctype = "<?xml version=\"1.0\"?><!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]><network/>";
        String entity = "<!ENTITY xxe SYSTEM \"http://127.0.0.1:9/decoy\">";
        String xinclude = "<network xmlns:xi=\"http://www.w3.org/2001/XInclude\"><xi:include href=\"file:///etc/passwd\"/></network>";

        assertInvalidModel(loader, "XIIDM", utf8(doctype));
        assertInvalidModel(loader, "XIIDM", utf8(entity));
        assertInvalidModel(loader, "XIIDM", utf8(xinclude));
        assertInvalidModel(loader, "IEEE_CDF", utf8(doctype));
        assertInvalidModel(loader, "MATPOWER", utf8(entity));

        assertThatThrownBy(() -> NetworkModelLoader.rejectXxeTokens(utf8("<!DoCtYpE network>")))
                .isInstanceOf(SimulationException.class)
                .satisfies(e -> assertThat(((SimulationException) e).getCode()).isEqualTo("SIM-400-003"));
    }

    @Test
    void malformedAndEmptyModelsAreRejectedWithSim400003() {
        assertInvalidModel(loader, "XIIDM", new byte[0]);
        assertInvalidModel(loader, "XIIDM", null);
        assertInvalidModel(loader, "XIIDM", utf8("not xml at all"));
        assertInvalidModel(loader, "XIIDM", utf8("<?xml version=\"1.0\"?><notIidm/>"));
        assertInvalidModel(loader, "XIIDM", utf8("<network><broken></network>"));
        assertInvalidModel(loader, "IEEE_CDF", utf8("garbage"));
        assertInvalidModel(loader, "MATPOWER", utf8("mpc.branch = [];"));
        assertInvalidModel(loader, "CGMES", ieee14Xiidm());
        assertInvalidModel(loader, "", ieee14Xiidm());
    }
}
