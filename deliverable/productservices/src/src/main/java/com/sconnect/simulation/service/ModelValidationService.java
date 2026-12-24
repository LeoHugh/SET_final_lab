package com.sconnect.simulation.service;

import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Line;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.TwoWindingsTransformer;
import com.sconnect.simulation.model.SimulationContracts.ElementSummary;
import com.sconnect.simulation.model.SimulationContracts.ModelValidationRequest;
import com.sconnect.simulation.model.SimulationContracts.ModelValidationResponse;
import com.sconnect.simulation.model.SimulationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;

/**
 * Validates an uploaded custom model stored in the shared storage:
 * presence, size window 1..20971520 bytes, mandatory SHA-256 recomputation and IIDM load.
 */
@Service
public class ModelValidationService {

    public static final int MAX_MODEL_BYTES = 20 * 1024 * 1024;

    private final SharedStorageService storage;
    private final NetworkModelLoader modelLoader;

    @Autowired
    public ModelValidationService(SharedStorageService storage, NetworkModelLoader modelLoader) {
        this.storage = storage;
        this.modelLoader = modelLoader;
    }

    public ModelValidationResponse validate(ModelValidationRequest request) {
        if (request == null) {
            throw invalid("Model validation request is required");
        }
        String format = NetworkModelLoader.normalizeFormat(request.format());
        if (request.objectKey() == null || request.objectKey().isBlank()) {
            throw invalid("objectKey is required");
        }
        if (request.sha256() == null || request.sha256().isBlank()) {
            throw invalid("sha256 is required");
        }
        Path path = storage.resolve(request.objectKey());
        if (!Files.isRegularFile(path)) {
            throw invalid("Model file is not present in shared storage");
        }
        long size;
        try {
            size = Files.size(path);
        } catch (IOException e) {
            throw invalid("Model file could not be read from shared storage");
        }
        if (size < 1 || size > MAX_MODEL_BYTES) {
            throw invalid("Model file size is outside the allowed range 1.." + MAX_MODEL_BYTES + " bytes");
        }
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(path);
        } catch (IOException e) {
            throw invalid("Model file could not be read from shared storage");
        }
        if (bytes.length < 1 || bytes.length > MAX_MODEL_BYTES) {
            throw invalid("Model file size is outside the allowed range 1.." + MAX_MODEL_BYTES + " bytes");
        }
        String actualSha256 = SharedStorageService.sha256Hex(bytes);
        if (!actualSha256.equalsIgnoreCase(request.sha256().trim())) {
            throw new SimulationException("SIM-400-003",
                    "Model file SHA-256 mismatch",
                    false,
                    "INVALID_MODEL",
                    Map.of("objectKey", request.objectKey()));
        }
        Network network = modelLoader.load(format, bytes);
        return summarize(network);
    }

    static ModelValidationResponse summarize(Network network) {
        int busCount = (int) network.getBusView().getBusStream().count();
        List<String> loadIds = sort(StreamSupport.stream(network.getLoads().spliterator(), false).map(Load::getId));
        List<String> generatorIds = sort(StreamSupport.stream(network.getGenerators().spliterator(), false)
                .map(Generator::getId));
        List<String> branchIds = sort(network.getLineStream().map(Line::getId));
        List<String> transformerIds = sort(network.getTwoWindingsTransformerStream().map(TwoWindingsTransformer::getId));
        ElementSummary summary = new ElementSummary(loadIds, generatorIds, branchIds, transformerIds);
        return new ModelValidationResponse(
                busCount,
                network.getBranchCount(),
                network.getGeneratorCount(),
                summary);
    }

    private static List<String> sort(java.util.stream.Stream<String> ids) {
        return ids.sorted(Comparator.naturalOrder()).toList();
    }

    private static SimulationException invalid(String message) {
        return new SimulationException("SIM-400-003", message, false, "INVALID_MODEL", Map.of());
    }
}
