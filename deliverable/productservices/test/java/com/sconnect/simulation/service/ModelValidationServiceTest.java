package com.sconnect.simulation.service;

import com.sconnect.simulation.model.SimulationContracts.ModelValidationRequest;
import com.sconnect.simulation.model.SimulationContracts.ModelValidationResponse;
import com.sconnect.simulation.model.SimulationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelValidationServiceTest {

    private static final String OBJECT_KEY = "simulation/models/t1/m1/model.xiidm";

    private static final String MATPOWER_CASE = """
            mpc.baseMVA = 100;
            mpc.bus = [
              1 3 0 0 0 0 1 1 0 230 1 1.1 0.9;
              2 1 20 10 0 0 1 1 0 230 1 1.1 0.9;
              3 2 0 0 0 0 1 1 0 115 1 1.1 0.9;
            ];
            mpc.gen = [
              1 30 0 100 -100 1.00 100 1 100 0;
              3 10 0 100 -100 1.02 100 1 50 0;
            ];
            mpc.branch = [
              1 2 0.01 0.10 0.02 100 100 100 0    0 1 -360 360;
              1 3 0.00 0.05 0.00 100 100 100 0.95 0 1 -360 360;
            ];
            """;

    @TempDir
    Path storageRoot;

    private SharedStorageService storage;
    private ModelValidationService service;

    @BeforeEach
    void setUp() {
        storage = new SharedStorageService(storageRoot);
        service = new ModelValidationService(storage, new NetworkModelLoader());
    }

    private static void assertInvalid(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call)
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
    void validatesStoredXiidmAndSummarizesElements() {
        byte[] bytes = new BuiltInCaseService().findCase("IEEE_14").orElseThrow().xiidmBytes();
        storage.write(OBJECT_KEY, bytes);

        ModelValidationResponse response = service.validate(
                new ModelValidationRequest("XIIDM", OBJECT_KEY, SharedStorageService.sha256Hex(bytes)));

        assertThat(response.busCount()).isEqualTo(14);
        assertThat(response.branchCount()).isEqualTo(20);
        assertThat(response.generatorCount()).isEqualTo(5);
        assertThat(response.elementSummary().loadIds()).isNotEmpty().isSorted();
        assertThat(response.elementSummary().generatorIds()).hasSize(5).isSorted();
        assertThat(response.elementSummary().branchIds()).isSorted();
        assertThat(response.elementSummary().transformerIds()).isSorted();
    }

    @Test
    void validatesStoredMatpowerModelAndReportsTransformersAndLines() {
        byte[] bytes = MATPOWER_CASE.getBytes(StandardCharsets.UTF_8);
        String key = "simulation/models/t1/m2/model.m";
        storage.write(key, bytes);

        ModelValidationResponse response = service.validate(
                new ModelValidationRequest("matpower", key, SharedStorageService.sha256Hex(bytes).toUpperCase()));

        assertThat(response.busCount()).isEqualTo(3);
        assertThat(response.branchCount()).isEqualTo(2);
        assertThat(response.generatorCount()).isEqualTo(2);
        assertThat(response.elementSummary().loadIds()).containsExactly("B2-L");
        assertThat(response.elementSummary().generatorIds()).containsExactly("B1-G", "B3-G");
        assertThat(response.elementSummary().branchIds()).containsExactly("L1-2-1");
        assertThat(response.elementSummary().transformerIds()).containsExactly("T1-3-1");
        assertThat(response.elementSummary().loadIds()).isEqualTo(List.of("B2-L"));
    }

    @Test
    void rejectsMissingOrBlankRequestFields() {
        assertInvalid(() -> service.validate(null));
        assertInvalid(() -> service.validate(new ModelValidationRequest(null, OBJECT_KEY, "a".repeat(64))));
        assertInvalid(() -> service.validate(new ModelValidationRequest("XIIDM", null, "a".repeat(64))));
        assertInvalid(() -> service.validate(new ModelValidationRequest("XIIDM", "  ", "a".repeat(64))));
        assertInvalid(() -> service.validate(new ModelValidationRequest("XIIDM", OBJECT_KEY, null)));
        assertInvalid(() -> service.validate(new ModelValidationRequest("XIIDM", OBJECT_KEY, " ")));
    }

    @Test
    void rejectsHashMismatch() {
        byte[] bytes = new BuiltInCaseService().findCase("IEEE_14").orElseThrow().xiidmBytes();
        storage.write(OBJECT_KEY, bytes);

        assertInvalid(() -> service.validate(new ModelValidationRequest("XIIDM", OBJECT_KEY, "0".repeat(64))));
    }

    @Test
    void rejectsMissingObjectAndUnsafeObjectKey() {
        assertInvalid(() -> service.validate(
                new ModelValidationRequest("XIIDM", OBJECT_KEY, "a".repeat(64))));
        assertInvalid(() -> service.validate(
                new ModelValidationRequest("XIIDM", "../escape.xiidm", "a".repeat(64))));
    }

    @Test
    void rejectsEmptyFile() {
        storage.write(OBJECT_KEY, new byte[0]);

        assertInvalid(() -> service.validate(
                new ModelValidationRequest("XIIDM", OBJECT_KEY, SharedStorageService.sha256Hex(new byte[0]))));
    }

    @Test
    void rejectsFileLargerThanTwentyMegabytes() throws Exception {
        Path target = storageRoot.resolve(OBJECT_KEY);
        java.nio.file.Files.createDirectories(target.getParent());
        try (RandomAccessFile file = new RandomAccessFile(target.toFile(), "rw")) {
            file.setLength(ModelValidationService.MAX_MODEL_BYTES + 1L);
        }

        assertInvalid(() -> service.validate(
                new ModelValidationRequest("XIIDM", OBJECT_KEY, "a".repeat(64))));
    }

    @Test
    void rejectsMalformedAndXxeContent() {
        byte[] garbage = "this is definitely not an iidm model".getBytes(StandardCharsets.UTF_8);
        String key = "simulation/models/t1/m3/model.xiidm";
        storage.write(key, garbage);
        assertInvalid(() -> service.validate(
                new ModelValidationRequest("XIIDM", key, SharedStorageService.sha256Hex(garbage))));

        byte[] xxe = ("<?xml version=\"1.0\"?><!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>"
                + "<network/>").getBytes(StandardCharsets.UTF_8);
        String xxeKey = "simulation/models/t1/m4/model.xiidm";
        storage.write(xxeKey, xxe);
        assertInvalid(() -> service.validate(
                new ModelValidationRequest("XIIDM", xxeKey, SharedStorageService.sha256Hex(xxe))));
    }

    @Test
    void validatesCustomModelStoredInClusterRedisObjectStore() throws Exception {
        byte[] bytes = new BuiltInCaseService().findCase("IEEE_14").orElseThrow().xiidmBytes();
        try (FakeRedisServer redis = new FakeRedisServer();
             SimulationRedisClient client = new SimulationRedisClient(Map.of(
                     SimulationRedisClient.ENV_REDIS_HOST, "127.0.0.1",
                     SimulationRedisClient.ENV_REDIS_PORT, Integer.toString(redis.port())))) {
            SharedStorageService clusterStorage = new SharedStorageService(
                    storageRoot.resolve("disabled"), client, true);
            clusterStorage.write(OBJECT_KEY, bytes);
            ModelValidationService clusterService = new ModelValidationService(clusterStorage, new NetworkModelLoader());

            ModelValidationResponse response = clusterService.validate(
                    new ModelValidationRequest("XIIDM", OBJECT_KEY, SharedStorageService.sha256Hex(bytes)));

            assertThat(response.busCount()).isEqualTo(14);
            assertThat(redis.raw(OBJECT_KEY)).isEqualTo(bytes);

            clusterStorage.delete(OBJECT_KEY);
            assertInvalid(() -> clusterService.validate(
                    new ModelValidationRequest("XIIDM", OBJECT_KEY, SharedStorageService.sha256Hex(bytes))));
        }
    }
}
