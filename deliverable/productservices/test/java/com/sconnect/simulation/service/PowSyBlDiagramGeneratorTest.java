package com.sconnect.simulation.service;

import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.serde.NetworkSerDe;
import com.sconnect.simulation.model.SimulationContracts.VoltageLimitsDto;
import com.sconnect.simulation.model.SimulationException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PowSyBlDiagramGeneratorTest {

    private static final Pattern NON_EMPTY_TEXT = Pattern.compile(
            "<text\\b[^>]*>\\s*[^<\\s][^<]*</text>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private final BuiltInCaseService cases = new BuiltInCaseService();
    private final PowSyBlLoadFlowSolver solver = new PowSyBlLoadFlowSolver();
    private final PowSyBlDiagramGenerator generator = new PowSyBlDiagramGenerator();

    private Network solvedNetwork(String caseCode) {
        byte[] bytes = cases.findCase(caseCode).orElseThrow().xiidmBytes();
        Network network = NetworkSerDe.read(new ByteArrayInputStream(bytes));
        solver.solve(network, "task-diagram", "model-diagram", SharedStorageService.sha256Hex(bytes),
                new com.sconnect.simulation.model.SimulationContracts.LoadFlowRequestParameters(
                        "AC", 1e-6, 50, 1.0, null,
                        new VoltageLimitsDto(0.9, 1.1), 200.0, true, "SLD"));
        return network;
    }

    private static String text(byte[] svgBytes) {
        return new String(svgBytes, StandardCharsets.UTF_8);
    }

    private static void assertSafeSvgContent(String svg) {
        assertThat(svg).contains("<svg");
        assertThat(svg.toLowerCase(Locale.ROOT)).doesNotContain("<script");
        assertThat(svg.toLowerCase(Locale.ROOT)).doesNotContain("javascript:");
        assertThat(svg.toLowerCase(Locale.ROOT)).doesNotContain("<foreignobject");
        assertThat(Pattern.compile("\\bon[a-z]+\\s*=", Pattern.CASE_INSENSITIVE).matcher(svg).find())
                .isFalse();
        assertThat(NON_EMPTY_TEXT.matcher(svg).find()).isTrue();
    }

    @Test
    void sldIeee14IsSafeTextualAndByteIdenticalAcrossTwoRuns() {
        Network networkA = solvedNetwork("IEEE_14");
        long start = System.nanoTime();
        byte[] first = generator.generate(networkA, "SLD");
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        byte[] second = generator.generate(networkA, "SLD");

        String svg = text(first);
        assertThat(svg).startsWith("<?xml").contains("<svg");
        assertSafeSvgContent(svg);
        assertThat(SharedStorageService.sha256Hex(first))
                .isEqualTo(SharedStorageService.sha256Hex(second));
        assertThat(elapsedMs).isLessThan(5_000L);
    }

    @Test
    void sldIeee118IsSafeAndDeterministic() {
        Network network = solvedNetwork("IEEE_118");
        long start = System.nanoTime();
        byte[] first = generator.generate(network, "SLD");
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        byte[] second = generator.generate(network, "SLD");

        String svg = text(first);
        assertSafeSvgContent(svg);
        assertThat(SharedStorageService.sha256Hex(first))
                .isEqualTo(SharedStorageService.sha256Hex(second));
        assertThat(elapsedMs).isLessThan(5_000L);
    }

    @Test
    void nadIeee30IsVectorDeterministicAndShowsBusVoltageAndFlow() {
        Network network = solvedNetwork("IEEE_30");
        long start = System.nanoTime();
        byte[] first = generator.generate(network, "NAD");
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        byte[] second = generator.generate(network, "NAD");

        String svg = text(first);
        assertThat(svg).contains("<svg xmlns=\"http://www.w3.org/2000/svg\"");
        assertThat(svg).contains("<line");
        assertThat(svg).contains("<circle");
        assertSafeSvgContent(svg);
        Bus firstBus = network.getBusView().getBusStream()
                .sorted(java.util.Comparator.comparing(Bus::getId))
                .findFirst()
                .orElseThrow();
        assertThat(svg).contains(escape(firstBus.getId()));
        assertThat(svg).contains("kV /");
        assertThat(svg).contains("P=");
        assertThat(SharedStorageService.sha256Hex(first))
                .isEqualTo(SharedStorageService.sha256Hex(second));
        assertThat(elapsedMs).isLessThan(1_000L);
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    private static final String VALID_SVG =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"100\" height=\"40\">"
                    + "<text x=\"10\" y=\"20\">Bus 1</text></svg>";

    private static void assertRejected(String svg) {
        assertThatThrownBy(() -> new PowSyBlDiagramGenerator().validateSafeSvg(svg))
                .isInstanceOf(SimulationException.class)
                .satisfies(e -> {
                    SimulationException se = (SimulationException) e;
                    assertThat(se.getCode()).isEqualTo("SIM-500-001");
                    assertThat(se.getReason()).isEqualTo("UNSAFE_DIAGRAM");
                    assertThat(se.getMessage()).contains("UNSAFE_DIAGRAM");
                });
    }

    @Test
    void validateSafeSvgAcceptsGeneratedContent() {
        new PowSyBlDiagramGenerator().validateSafeSvg(VALID_SVG);
    }

    @Test
    void validateSafeSvgRejectsScriptTag() {
        assertRejected(VALID_SVG.replace("</svg>", "<script>alert(1)</script></svg>"));
    }

    @Test
    void validateSafeSvgRejectsInlineEventAttribute() {
        assertRejected(VALID_SVG.replace("<text ", "<text onclick=\"alert(1)\" "));
    }

    @Test
    void validateSafeSvgRejectsJavascriptUri() {
        assertRejected(VALID_SVG.replace("</svg>", "<a href=\"javascript:alert(1)\">x</a></svg>"));
    }

    @Test
    void validateSafeSvgRejectsForeignObject() {
        assertRejected(VALID_SVG.replace("</svg>",
                "<foreignObject width=\"10\" height=\"10\"><div xmlns=\"http://www.w3.org/1999/xhtml\">x</div></foreignObject></svg>"));
    }

    @Test
    void validateSafeSvgRejectsBlankOrMissingText() {
        assertRejected("");
        assertRejected("<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>");
        assertRejected("<svg xmlns=\"http://www.w3.org/2000/svg\"><text>   </text></svg>");
    }
}
