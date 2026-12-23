package com.sconnect.simulation.service;

import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.serde.ExportOptions;
import com.powsybl.iidm.serde.NetworkSerDe;
import com.powsybl.ieeecdf.converter.IeeeCdfNetworkFactory;
import com.sconnect.simulation.model.SimulationContracts.BuiltInCaseDescriptor;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Exports the built-in IEEE 14/30/118 cases as stable XIIDM snapshots and exposes topology metadata.
 */
@Service
public class BuiltInCaseService {

    public static final String CASE_IEEE_14 = "IEEE_14";
    public static final String CASE_IEEE_30 = "IEEE_30";
    public static final String CASE_IEEE_118 = "IEEE_118";

    private final Map<String, BuiltInCase> cases = new LinkedHashMap<>();

    public BuiltInCaseService() {
        register(CASE_IEEE_14, "IEEE 14-bus test case", IeeeCdfNetworkFactory::create14);
        register(CASE_IEEE_30, "IEEE 30-bus test case", IeeeCdfNetworkFactory::create30);
        register(CASE_IEEE_118, "IEEE 118-bus test case", IeeeCdfNetworkFactory::create118);
    }

    private void register(String caseCode, String name, java.util.function.Supplier<Network> factory) {
        Network network = factory.get();
        byte[] xiidmBytes = exportXiidm(network);
        String sha256 = sha256Hex(xiidmBytes);
        BuiltInCaseDescriptor descriptor = new BuiltInCaseDescriptor(
                caseCode,
                name,
                "XIIDM",
                (int) network.getBusView().getBusStream().count(),
                network.getBranchCount(),
                network.getGeneratorCount(),
                sha256,
                xiidmBytes.length);
        cases.put(caseCode, new BuiltInCase(descriptor, xiidmBytes));
    }

    private static byte[] exportXiidm(Network network) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NetworkSerDe.write(network, new ExportOptions(), out);
        return out.toByteArray();
    }

    public List<BuiltInCaseDescriptor> listDescriptors() {
        return cases.values().stream().map(BuiltInCase::descriptor).toList();
    }

    public Optional<BuiltInCaseDescriptor> findDescriptor(String caseCode) {
        BuiltInCase entry = cases.get(caseCode);
        return entry == null ? Optional.empty() : Optional.of(entry.descriptor());
    }

    public Optional<BuiltInCase> findCase(String caseCode) {
        return Optional.ofNullable(cases.get(caseCode));
    }

    private static String sha256Hex(byte[] data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    public record BuiltInCase(BuiltInCaseDescriptor descriptor, byte[] xiidmBytes) {
        public BuiltInCase {
            xiidmBytes = xiidmBytes.clone();
        }

        @Override
        public byte[] xiidmBytes() {
            return xiidmBytes.clone();
        }

        public String utf8Name() {
            return new String(xiidmBytes, StandardCharsets.UTF_8);
        }
    }
}
