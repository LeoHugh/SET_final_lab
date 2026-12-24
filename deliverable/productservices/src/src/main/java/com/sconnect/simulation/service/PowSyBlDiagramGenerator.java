package com.sconnect.simulation.service;

import com.powsybl.iidm.network.Branch;
import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.VoltageLevel;
import com.powsybl.sld.SingleLineDiagram;
import com.powsybl.sld.SldParameters;
import com.powsybl.sld.svg.SvgParameters;
import com.sconnect.simulation.model.SimulationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Deterministic SLD/NAD SVG generator with a mandatory server-side zero-XSS screen.
 *
 * <p>SLD uses PowSyBl {@code SingleLineDiagram.drawVoltageLevel} on a deterministic primary
 * voltage level; NAD is emitted by a pure deterministic vector generator (no
 * {@code foreignObject}, no random ids, no timestamps) so repeated runs are byte-identical.</p>
 */
@Service
public class PowSyBlDiagramGenerator {

    public static final String TYPE_SLD = "SLD";
    public static final String TYPE_NAD = "NAD";
    public static final String UNSAFE_DIAGRAM_REASON = "UNSAFE_DIAGRAM";

    private static final Logger log = LoggerFactory.getLogger(PowSyBlDiagramGenerator.class);

    private static final Pattern TEXT_TAG = Pattern.compile("<text\\b[^>]*>(.*?)</text>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern EVENT_ATTRIBUTE = Pattern.compile("\\bon[a-z]+\\s*=",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern INNER_TAG = Pattern.compile("<[^>]*>");

    private final SldParameters sldParameters;

    public PowSyBlDiagramGenerator() {
        SvgParameters svgParameters = new SvgParameters()
                .setUseName(false)
                .setShowGrid(false)
                .setTooltipEnabled(false)
                .setSvgWidthAndHeightAdded(true)
                .setDiagramName("sconnect-sld");
        this.sldParameters = new SldParameters().setSvgParameters(svgParameters);
    }

    /**
     * Generates a validated, safe SVG document for the given diagram type ({@code SLD} or
     * {@code NAD}, defaulting to {@code SLD} when blank).
     */
    public byte[] generate(Network network, String diagramType) {
        if (network == null) {
            throw new SimulationException("SIM-400-003", "Model has not been loaded", false, "INVALID_MODEL", Map.of());
        }
        String type = normalizeDiagramType(diagramType);
        String svg = switch (type) {
            case TYPE_SLD -> generateSld(network);
            case TYPE_NAD -> generateNad(network);
            default -> throw unsupportedType(type);
        };
        validateSafeSvg(svg);
        return svg.getBytes(StandardCharsets.UTF_8);
    }

    public static String normalizeDiagramType(String raw) {
        if (raw == null || raw.isBlank()) {
            return TYPE_SLD;
        }
        String trimmed = raw.trim();
        if (!TYPE_SLD.equals(trimmed) && !TYPE_NAD.equals(trimmed)) {
            throw unsupportedType(trimmed);
        }
        return trimmed;
    }

    private static SimulationException unsupportedType(String raw) {
        return new SimulationException("SIM-400-001",
                "Unsupported diagramType: " + raw,
                false,
                "INVALID_MODEL",
                Map.of("field", "diagramType", "rejectedValue", String.valueOf(raw), "expected", "SLD or NAD"));
    }

    // --- SLD (PowSyBl SingleLineDiagram) ---

    private String generateSld(Network network) {
        String primaryVlId = selectPrimaryVoltageLevel(network);
        try {
            StringWriter svgWriter = new StringWriter();
            StringWriter metadataWriter = new StringWriter();
            SingleLineDiagram.drawVoltageLevel(network, primaryVlId, svgWriter, metadataWriter, sldParameters);
            return svgWriter.toString();
        } catch (SimulationException e) {
            throw e;
        } catch (RuntimeException e) {
            log.error("SLD generation failed for voltageLevel={} : {}", primaryVlId, e.getMessage());
            throw new SimulationException("SIM-500-001",
                    "Diagram generation failed",
                    true,
                    "INTERNAL_ERROR",
                    Map.of("diagramType", TYPE_SLD, "voltageLevel", primaryVlId));
        }
    }

    /**
     * Deterministic primary voltage level rule: the lexicographically first voltage level that
     * hosts at least one generator (slack/generation candidate), or the lexicographically first
     * voltage level when the network has no generators.
     */
    public static String selectPrimaryVoltageLevel(Network network) {
        List<String> vlIds = network.getVoltageLevelStream()
                .map(Identifiable::getId)
                .sorted()
                .toList();
        if (vlIds.isEmpty()) {
            throw new SimulationException("SIM-500-001",
                    "Network has no voltage level to draw",
                    false,
                    "INTERNAL_ERROR",
                    Map.of("diagramType", TYPE_SLD));
        }
        Set<String> generatorVlIds = network.getGeneratorStream()
                .map(Generator::getTerminal)
                .map(Terminal::getVoltageLevel)
                .map(Identifiable::getId)
                .collect(Collectors.toSet());
        return vlIds.stream()
                .filter(generatorVlIds::contains)
                .findFirst()
                .orElse(vlIds.get(0));
    }

    // --- NAD (pure deterministic vector SVG) ---

    private String generateNad(Network network) {
        try {
            List<Bus> buses = network.getBusView().getBusStream()
                    .sorted(Comparator.comparing(Bus::getId))
                    .toList();
            int busCount = buses.size();
            int columns = Math.max(1, (int) Math.ceil(Math.sqrt(Math.max(1, busCount))));
            int rows = Math.max(1, (int) Math.ceil(busCount / (double) columns));
            int cellWidth = 180;
            int cellHeight = 130;
            int marginX = 80;
            int marginY = 90;
            int width = marginX * 2 + columns * cellWidth;
            int height = marginY * 2 + rows * cellHeight;

            Map<String, int[]> positions = new LinkedHashMap<>();
            for (int i = 0; i < buses.size(); i++) {
                int col = i % columns;
                int row = i / columns;
                positions.put(buses.get(i).getId(),
                        new int[]{marginX + col * cellWidth + cellWidth / 2,
                                marginY + row * cellHeight + cellHeight / 2});
            }

            StringBuilder svg = new StringBuilder(4096);
            svg.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
            svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"").append(width)
                    .append("\" height=\"").append(height)
                    .append("\" viewBox=\"0 0 ").append(width).append(' ').append(height).append("\">\n");
            svg.append("  <rect x=\"0\" y=\"0\" width=\"").append(width).append("\" height=\"")
                    .append(height).append("\" fill=\"#ffffff\"/>\n");
            svg.append("  <text x=\"20\" y=\"28\" font-family=\"sans-serif\" font-size=\"16\" fill=\"#111111\">")
                    .append(escapeXml("SConnect Network Area Diagram: " + network.getId()))
                    .append("</text>\n");
            svg.append("  <g id=\"branches\" stroke=\"#555555\" stroke-width=\"2\" fill=\"none\">\n");
            appendBranches(svg, network, positions);
            svg.append("  </g>\n");
            svg.append("  <g id=\"buses\">\n");
            appendBuses(svg, buses, positions);
            svg.append("  </g>\n");
            svg.append("</svg>\n");
            return svg.toString();
        } catch (SimulationException e) {
            throw e;
        } catch (RuntimeException e) {
            log.error("NAD generation failed: {}", e.getMessage());
            throw new SimulationException("SIM-500-001",
                    "Diagram generation failed",
                    true,
                    "INTERNAL_ERROR",
                    Map.of("diagramType", TYPE_NAD));
        }
    }

    private static void appendBuses(StringBuilder svg, List<Bus> buses, Map<String, int[]> positions) {
        for (Bus bus : buses) {
            int[] pos = positions.get(bus.getId());
            int x = pos[0];
            int y = pos[1];
            double nominalV = bus.getVoltageLevel().getNominalV();
            double vKv = bus.getV();
            String voltageText;
            if (Double.isFinite(vKv) && nominalV > 0.0) {
                voltageText = String.format(Locale.ROOT, "%.2f kV / %.3f pu", vKv, vKv / nominalV);
            } else if (nominalV > 0.0) {
                voltageText = String.format(Locale.ROOT, "0.00 kV / N/A pu (%.2f kV nominal)", nominalV);
            } else {
                voltageText = "N/A kV / N/A pu";
            }
            svg.append("    <circle cx=\"").append(x).append("\" cy=\"").append(y)
                    .append("\" r=\"14\" fill=\"#e8f1fb\" stroke=\"#1f5fa8\" stroke-width=\"2\"/>\n");
            svg.append("    <text x=\"").append(x).append("\" y=\"").append(y - 22)
                    .append("\" text-anchor=\"middle\" font-family=\"sans-serif\" font-size=\"12\" fill=\"#111111\">")
                    .append(escapeXml(bus.getId())).append("</text>\n");
            svg.append("    <text x=\"").append(x).append("\" y=\"").append(y + 32)
                    .append("\" text-anchor=\"middle\" font-family=\"sans-serif\" font-size=\"10\" fill=\"#333333\">")
                    .append(escapeXml(voltageText)).append("</text>\n");
        }
    }

    private static void appendBranches(StringBuilder svg, Network network, Map<String, int[]> positions) {
        List<Branch<?>> branches = new ArrayList<>();
        network.getBranchStream().forEach(branches::add);
        branches.sort(Comparator.comparing(Branch::getId));
        for (Branch<?> branch : branches) {
            Bus fromBus = branch.getTerminal1().getBusView().getBus();
            Bus toBus = branch.getTerminal2().getBusView().getBus();
            if (fromBus == null || toBus == null) {
                continue;
            }
            int[] from = positions.get(fromBus.getId());
            int[] to = positions.get(toBus.getId());
            if (from == null || to == null) {
                continue;
            }
            double p1 = branch.getTerminal1().getP();
            boolean forward = !Double.isFinite(p1) || p1 >= 0.0;
            svg.append("    <line x1=\"").append(from[0]).append("\" y1=\"").append(from[1])
                    .append("\" x2=\"").append(to[0]).append("\" y2=\"").append(to[1]).append("\"/>\n");
            appendArrow(svg, from, to, forward);
            double midX = (from[0] + to[0]) / 2.0;
            double midY = (from[1] + to[1]) / 2.0;
            String flow = Double.isFinite(p1)
                    ? String.format(Locale.ROOT, "P=%.2f MW %s", p1, forward ? "->" : "<-")
                    : "P=N/A";
            svg.append("    <text x=\"").append(fmt(midX)).append("\" y=\"").append(fmt(midY - 6))
                    .append("\" text-anchor=\"middle\" font-family=\"sans-serif\" font-size=\"9\" fill=\"#444444\">")
                    .append(escapeXml(branch.getId() + " " + flow)).append("</text>\n");
        }
    }

    /**
     * Draws a small arrow head along the branch segment. Direction follows the active power
     * sign convention of the solved network (positive p1 = fromBus -> toBus).
     */
    private static void appendArrow(StringBuilder svg, int[] from, int[] to, boolean forward) {
        double dx = to[0] - from[0];
        double dy = to[1] - from[1];
        double length = Math.hypot(dx, dy);
        if (length < 1.0) {
            return;
        }
        double ux = dx / length;
        double uy = dy / length;
        if (!forward) {
            ux = -ux;
            uy = -uy;
        }
        double tipX = (from[0] + to[0]) / 2.0 + ux * 8.0;
        double tipY = (from[1] + to[1]) / 2.0 + uy * 8.0;
        double baseX = (from[0] + to[0]) / 2.0 - ux * 4.0;
        double baseY = (from[1] + to[1]) / 2.0 - uy * 4.0;
        double perpX = -uy;
        double perpY = ux;
        svg.append("    <line x1=\"").append(fmt(baseX + perpX * 5.0)).append("\" y1=\"")
                .append(fmt(baseY + perpY * 5.0)).append("\" x2=\"").append(fmt(tipX))
                .append("\" y2=\"").append(fmt(tipY)).append("\"/>\n");
        svg.append("    <line x1=\"").append(fmt(baseX - perpX * 5.0)).append("\" y1=\"")
                .append(fmt(baseY - perpY * 5.0)).append("\" x2=\"").append(fmt(tipX))
                .append("\" y2=\"").append(fmt(tipY)).append("\"/>\n");
    }

    private static String fmt(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static String escapeXml(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&apos;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    // --- mandatory server-side zero-XSS screen ---

    /**
     * Rejects empty documents, documents without a non-empty {@code <text>} label and any of the
     * four forbidden payload classes: {@code <script}, inline event attributes
     * ({@code on*=\u0020}), {@code javascript:} and {@code <foreignObject>}.
     */
    public void validateSafeSvg(String svg) {
        if (svg == null || svg.isBlank()) {
            rejectUnsafe("EMPTY_SVG");
        }
        String lower = svg.toLowerCase(Locale.ROOT);
        if (!lower.contains("<svg")) {
            rejectUnsafe("MISSING_SVG_ROOT");
        }
        if (lower.contains("<script")) {
            rejectUnsafe("SCRIPT_TAG");
        }
        if (EVENT_ATTRIBUTE.matcher(lower).find()) {
            rejectUnsafe("EVENT_ATTRIBUTE");
        }
        if (lower.contains("javascript:")) {
            rejectUnsafe("JAVASCRIPT_URI");
        }
        if (lower.contains("<foreignobject")) {
            rejectUnsafe("FOREIGN_OBJECT");
        }
        if (!hasNonEmptyText(svg)) {
            rejectUnsafe("MISSING_TEXT");
        }
    }

    private static boolean hasNonEmptyText(String svg) {
        var matcher = TEXT_TAG.matcher(svg);
        while (matcher.find()) {
            String content = matcher.group(1);
            String stripped = INNER_TAG.matcher(content).replaceAll("");
            stripped = stripped.replace("&nbsp;", "")
                    .replace("&#160;", "")
                    .replace("&#xa0;", "")
                    .replace("&#xA0;", "")
                    .trim();
            if (!stripped.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static void rejectUnsafe(String violation) {
        log.error("AUDIT unsafe SVG diagram rejected: violation={} reason={}", violation, UNSAFE_DIAGRAM_REASON);
        throw new SimulationException("SIM-500-001",
                UNSAFE_DIAGRAM_REASON,
                false,
                UNSAFE_DIAGRAM_REASON,
                Map.of("violation", violation));
    }
}
