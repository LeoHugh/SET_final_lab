package com.sconnect.simulation.service;

import com.sconnect.simulation.model.SimulationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SharedStorageServiceTest {

    @TempDir
    Path storageRoot;

    @Test
    void writeThenReadRoundTripsAndVerifiesSha() {
        SharedStorageService storage = new SharedStorageService(storageRoot);
        byte[] content = "{\"hello\":\"world\"}".getBytes(StandardCharsets.UTF_8);
        String key = "simulation/models/t1/m1/model.xiidm";

        storage.write(key, content);

        byte[] read = storage.read(key, SharedStorageService.sha256Hex(content));
        assertThat(read).isEqualTo(content);
        assertThat(Files.isRegularFile(storageRoot.resolve(key))).isTrue();
    }

    @Test
    void tamperedHashIsRejectedWithSim400003() {
        SharedStorageService storage = new SharedStorageService(storageRoot);
        String key = "simulation/models/t1/m1/model.xiidm";
        storage.write(key, "original".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> storage.read(key, "0".repeat(64)))
                .isInstanceOf(SimulationException.class)
                .satisfies(e -> {
                    SimulationException se = (SimulationException) e;
                    assertThat(se.getCode()).isEqualTo("SIM-400-003");
                    assertThat(se.httpStatus()).isEqualTo(400);
                });
    }

    @Test
    void pathTraversalKeysAreRejectedWithSim400003() {
        SharedStorageService storage = new SharedStorageService(storageRoot);
        String[] illegal = {
                "../etc/passwd",
                "simulation/../../etc/passwd",
                "/simulation/models/a/model.xiidm",
                "simulation\\models\\a\\model.xiidm",
                "simulation/%2e%2e/model.xiidm",
                "simulation//models/model.xiidm",
                "",
                "  "
        };
        for (String key : illegal) {
            assertThatThrownBy(() -> storage.resolve(key))
                    .as("key %s", key)
                    .isInstanceOf(SimulationException.class)
                    .satisfies(e -> assertThat(((SimulationException) e).getCode()).isEqualTo("SIM-400-003"));
        }
    }

    @Test
    void missingObjectReturnsSim404003() {
        SharedStorageService storage = new SharedStorageService(storageRoot);
        assertThatThrownBy(() -> storage.read("simulation/results/task-1/result.json", null))
                .isInstanceOf(SimulationException.class)
                .satisfies(e -> assertThat(((SimulationException) e).getCode()).isEqualTo("SIM-404-003"));
    }

    @Test
    void writeResultUsesContractKeyAndReturnsSha256() throws Exception {
        SharedStorageService storage = new SharedStorageService(storageRoot);
        byte[] content = "{\"schemaVersion\":\"1.0\"}".getBytes(StandardCharsets.UTF_8);

        SharedStorageService.ResultWrite write = storage.writeResult("2b9c9c33-0d4e-4f7f-9d8e-9c0a1b2c3d4e", content);

        assertThat(write.objectKey()).isEqualTo("simulation/results/2b9c9c33-0d4e-4f7f-9d8e-9c0a1b2c3d4e/result.json");
        assertThat(write.sha256()).isEqualTo(SharedStorageService.sha256Hex(content));
        assertThat(write.sizeBytes()).isEqualTo(content.length);
        Path file = storageRoot.resolve(write.objectKey());
        assertThat(Files.readAllBytes(file)).isEqualTo(content);
        assertThat(SharedStorageService.sha256Hex(Files.readAllBytes(file))).isEqualTo(write.sha256());
        // no temp leftovers
        try (var stream = Files.list(file.getParent())) {
            assertThat(stream.map(p -> p.getFileName().toString()).toList()).containsExactly("result.json");
        }
    }

    @Test
    void writeResultRejectsUnsafeTaskId() {
        SharedStorageService storage = new SharedStorageService(storageRoot);
        assertThatThrownBy(() -> storage.writeResult("../escape", new byte[]{1}))
                .isInstanceOf(SimulationException.class)
                .satisfies(e -> assertThat(((SimulationException) e).getCode()).isEqualTo("SIM-400-003"));
    }

    @Test
    void writeDiagramStoresSldAndNadAtFrozenPathsAndSerializesFrozenFields() throws Exception {
        SharedStorageService storage = new SharedStorageService(storageRoot);
        java.util.UUID taskId = java.util.UUID.fromString("2b9c9c33-0d4e-4f7f-9d8e-9c0a1b2c3d4e");
        byte[] sld = "<svg xmlns=\"http://www.w3.org/2000/svg\"><text>Bus 1</text></svg>"
                .getBytes(StandardCharsets.UTF_8);
        byte[] nad = "<svg xmlns=\"http://www.w3.org/2000/svg\"><text>Bus 1 NAD</text></svg>"
                .getBytes(StandardCharsets.UTF_8);

        var sldRef = storage.writeDiagram(taskId, "SLD", sld);
        var nadRef = storage.writeDiagram(taskId, "NAD", nad);

        assertThat(sldRef.type()).isEqualTo("SLD");
        assertThat(sldRef.objectKey()).isEqualTo("simulation/results/" + taskId + "/diagram-sld.svg");
        assertThat(sldRef.sha256()).isEqualTo(SharedStorageService.sha256Hex(sld));
        assertThat(sldRef.sha256()).matches("[0-9a-f]{64}");
        assertThat(Files.readAllBytes(storageRoot.resolve(sldRef.objectKey()))).isEqualTo(sld);

        assertThat(nadRef.type()).isEqualTo("NAD");
        assertThat(nadRef.objectKey()).isEqualTo("simulation/results/" + taskId + "/diagram-nad.svg");
        assertThat(nadRef.sha256()).isEqualTo(SharedStorageService.sha256Hex(nad));
        assertThat(Files.readAllBytes(storageRoot.resolve(nadRef.objectKey()))).isEqualTo(nad);

        String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(sldRef);
        assertThat(json).isEqualTo("{\"type\":\"SLD\",\"objectKey\":\"simulation/results/" + taskId
                + "/diagram-sld.svg\",\"sha256\":\"" + SharedStorageService.sha256Hex(sld) + "\"}");
    }

    @Test
    void writeDiagramRejectsUnknownTypeAndNullTaskId() {
        SharedStorageService storage = new SharedStorageService(storageRoot);
        java.util.UUID taskId = java.util.UUID.fromString("2b9c9c33-0d4e-4f7f-9d8e-9c0a1b2c3d4e");
        assertThatThrownBy(() -> storage.writeDiagram(taskId, "XYZ", new byte[]{1}))
                .isInstanceOf(SimulationException.class)
                .satisfies(e -> assertThat(((SimulationException) e).getCode()).isEqualTo("SIM-400-001"));
        assertThatThrownBy(() -> storage.writeDiagram(null, "SLD", new byte[]{1}))
                .isInstanceOf(SimulationException.class)
                .satisfies(e -> assertThat(((SimulationException) e).getCode()).isEqualTo("SIM-400-003"));
    }

    @Test
    void clusterModeStoresBinaryObjectsInRedisAndDisablesSharedDirectory() throws Exception {
        Path disabledDir = storageRoot.resolve("cluster-disabled");
        try (FakeRedisServer redis = new FakeRedisServer();
             SimulationRedisClient client = new SimulationRedisClient(Map.of(
                     SimulationRedisClient.ENV_REDIS_HOST, "127.0.0.1",
                     SimulationRedisClient.ENV_REDIS_PORT, Integer.toString(redis.port())))) {
            SharedStorageService storage = new SharedStorageService(disabledDir, client, true);
            assertThat(storage.isClusterMode()).isTrue();
            assertThat(Files.exists(disabledDir)).isFalse();

            byte[] model = "<?xml version=\"1.0\"?><network/>".getBytes(StandardCharsets.UTF_8);
            String modelKey = "simulation/models/t1/m1/model.xiidm";
            storage.write(modelKey, model);
            assertThat(redis.raw(modelKey)).isEqualTo(model);
            assertThat(storage.read(modelKey, SharedStorageService.sha256Hex(model))).isEqualTo(model);
            assertThat(storage.readOptional(modelKey)).contains(model);
            assertThat(storage.exists(modelKey)).isTrue();

            assertThatThrownBy(() -> storage.read(modelKey, "0".repeat(64)))
                    .isInstanceOf(SimulationException.class)
                    .satisfies(e -> assertThat(((SimulationException) e).getCode()).isEqualTo("SIM-400-003"));

            byte[] result = "{\"status\":\"COMPLETED\"}".getBytes(StandardCharsets.UTF_8);
            String taskId = "2b9c9c33-0d4e-4f7f-9d8e-9c0a1b2c3d4e";
            SharedStorageService.ResultWrite write = storage.writeResult(taskId, result);
            assertThat(redis.raw(write.objectKey())).isEqualTo(result);

            byte[] svg = "<svg><text>Bus 1</text></svg>".getBytes(StandardCharsets.UTF_8);
            UUID uuid = UUID.fromString(taskId);
            var diagram = storage.writeDiagram(uuid, "NAD", svg);
            assertThat(redis.raw(diagram.objectKey())).isEqualTo(svg);
            assertThat(storage.readOptional("simulation/results/" + taskId + "/diagram-nad.svg")).contains(svg);

            assertThat(storage.delete(modelKey)).isTrue();
            assertThat(storage.delete(modelKey)).isFalse();
            assertThat(storage.readOptional(modelKey)).isEmpty();
            assertThatThrownBy(() -> storage.read("simulation/results/" + taskId + "/missing", null))
                    .isInstanceOf(SimulationException.class)
                    .satisfies(e -> assertThat(((SimulationException) e).getCode()).isEqualTo("SIM-404-003"));

            assertThatThrownBy(storage::root)
                    .isInstanceOf(SimulationException.class)
                    .satisfies(e -> assertThat(((SimulationException) e).getCode()).isEqualTo("SIM-500-001"));
            assertThatThrownBy(() -> storage.resolve(modelKey))
                    .isInstanceOf(SimulationException.class)
                    .satisfies(e -> assertThat(((SimulationException) e).getCode()).isEqualTo("SIM-500-001"));
        }
    }

    @Test
    void clusterModeFailsClosedWithoutLocalFallbackWhenRedisIsUnreachable() {
        Path disabledDir = storageRoot.resolve("cluster-fail-closed");
        try (SimulationRedisClient client = new SimulationRedisClient(Map.of(
                SimulationRedisClient.ENV_REDIS_HOST, "127.0.0.1",
                SimulationRedisClient.ENV_REDIS_PORT, "1",
                SimulationRedisClient.ENV_REDIS_TIMEOUT_MS, "100"))) {
            SharedStorageService storage = new SharedStorageService(disabledDir, client, true);
            byte[] content = "data".getBytes(StandardCharsets.UTF_8);
            String key = "simulation/models/t1/m1/model.xiidm";

            assertThatThrownBy(() -> storage.write(key, content))
                    .isInstanceOf(SimulationException.class)
                    .satisfies(e -> {
                        SimulationException se = (SimulationException) e;
                        assertThat(se.getCode()).isEqualTo("SIM-503-001");
                        assertThat(se.httpStatus()).isEqualTo(503);
                    });
            assertThat(Files.exists(disabledDir)).isFalse();
            assertThatThrownBy(() -> storage.readOptional(key))
                    .isInstanceOf(SimulationException.class)
                    .satisfies(e -> assertThat(((SimulationException) e).getCode()).isEqualTo("SIM-503-001"));
            assertThatThrownBy(() -> storage.delete(key))
                    .isInstanceOf(SimulationException.class)
                    .satisfies(e -> assertThat(((SimulationException) e).getCode()).isEqualTo("SIM-503-001"));
        }
    }
}
