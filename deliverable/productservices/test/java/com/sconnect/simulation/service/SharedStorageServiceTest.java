package com.sconnect.simulation.service;

import com.sconnect.simulation.model.SimulationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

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
}
