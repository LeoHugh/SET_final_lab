package com.sconnect.simulation.service;

import com.powsybl.commons.datasource.ReadOnlyMemDataSource;
import com.powsybl.ieeecdf.converter.IeeeCdfImporter;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkFactory;
import com.powsybl.iidm.serde.NetworkSerDe;
import com.sconnect.simulation.model.SimulationException;
import org.springframework.stereotype.Service;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.XMLConstants;
import javax.xml.parsers.SAXParserFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Loads uploaded grid models of the three frozen formats into IIDM networks.
 * All formats go through the same XXE token screen; XIIDM is additionally parsed by a
 * hardened JAXP reader (no DOCTYPE, no external entities, no external DTD) before PowSyBl.
 */
@Service
public class NetworkModelLoader {

    public static final String FORMAT_XIIDM = "XIIDM";
    public static final String FORMAT_IEEE_CDF = "IEEE_CDF";
    public static final String FORMAT_MATPOWER = "MATPOWER";

    private static final String[] FORBIDDEN_TOKENS = {
            "<!doctype",
            "<!entity",
            "xi:include",
            "http://www.w3.org/2001/xinclude"
    };

    public Network load(String format, byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw invalid("Model file is empty");
        }
        String normalizedFormat = normalizeFormat(format);
        rejectXxeTokens(bytes);
        try {
            Network network = switch (normalizedFormat) {
                case FORMAT_XIIDM -> loadXiidm(bytes);
                case FORMAT_IEEE_CDF -> loadIeeeCdf(bytes);
                case FORMAT_MATPOWER -> MatpowerMFileParser.parse(bytes);
                default -> throw invalid("Unsupported model format: " + format);
            };
            if (network == null) {
                throw invalid("Model file could not be parsed");
            }
            return network;
        } catch (SimulationException e) {
            throw e;
        } catch (Exception e) {
            throw invalid("Model file could not be parsed as " + normalizedFormat);
        }
    }

    public static String normalizeFormat(String format) {
        if (format == null || format.isBlank()) {
            throw invalid("Model format is required");
        }
        return format.trim().toUpperCase(Locale.ROOT);
    }

    /**
     * Uniform XXE/XML-inclusion token screen applied to every format before parsing.
     */
    static void rejectXxeTokens(byte[] bytes) {
        String text = new String(bytes, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        for (String token : FORBIDDEN_TOKENS) {
            if (text.contains(token)) {
                throw invalid("Model file contains a forbidden XML construct");
            }
        }
    }

    private static Network loadXiidm(byte[] bytes) {
        precheckXml(bytes);
        try {
            return NetworkSerDe.read(new ByteArrayInputStream(bytes));
        } catch (RuntimeException e) {
            throw invalid("Model file could not be parsed as XIIDM");
        }
    }

    /**
     * Hardened JAXP pre-parse: rejects DOCTYPE declarations, external general/parameter
     * entities and external DTD loading before PowSyBl touches the stream.
     */
    private static void precheckXml(byte[] bytes) {
        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setXIncludeAware(false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            XMLReader reader = factory.newSAXParser().getXMLReader();
            reader.setContentHandler(new DefaultHandler());
            reader.setErrorHandler(new DefaultHandler());
            reader.setEntityResolver((publicId, systemId) -> {
                throw new SAXException("External entities are not allowed");
            });
            reader.parse(new InputSource(new ByteArrayInputStream(bytes)));
        } catch (Exception e) {
            throw invalid("Model file is not a well-formed XIIDM document");
        }
    }

    private static Network loadIeeeCdf(byte[] bytes) {
        try {
            ReadOnlyMemDataSource dataSource = new ReadOnlyMemDataSource("model");
            dataSource.putData("model.txt", bytes);
            return new IeeeCdfImporter().importData(dataSource, NetworkFactory.findDefault(), new Properties());
        } catch (RuntimeException e) {
            throw invalid("Model file could not be parsed as IEEE_CDF");
        }
    }

    private static SimulationException invalid(String message) {
        return new SimulationException("SIM-400-003", message, false, "INVALID_MODEL", Map.of());
    }
}
