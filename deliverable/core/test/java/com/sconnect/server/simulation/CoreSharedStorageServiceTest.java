// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation;

import com.sconnect.server.simulation.model.CoreSimulationContracts.DiagramType;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorCode;
import com.sconnect.server.simulation.model.CoreSimulationException;
import com.sconnect.server.simulation.service.CoreSharedStorageService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 1:1 unit tests for {@link CoreSharedStorageService}: frozen diagram object keys (AC-10-1) and the
 * optional diagram/byte reader used by {@code GET .../diagram} (AC-10-2, path-safety guard).
 */
class CoreSharedStorageServiceTest {

    private static final UUID TASK_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");

    @Test
    void diagramObjectKeyUsesFrozenLayoutAndDefaultsToSld() {
        assertThat(CoreSharedStorageService.diagramObjectKey(TASK_ID.toString(), DiagramType.SLD))
                .isEqualTo("simulation/results/" + TASK_ID + "/diagram-sld.svg");
        assertThat(CoreSharedStorageService.diagramObjectKey(TASK_ID.toString(), DiagramType.NAD))
                .isEqualTo("simulation/results/" + TASK_ID + "/diagram-nad.svg");
        assertThat(CoreSharedStorageService.diagramObjectKey(TASK_ID.toString(), null))
                .isEqualTo("simulation/results/" + TASK_ID + "/diagram-sld.svg");

        assertThatThrownBy(() -> CoreSharedStorageService.diagramObjectKey(null, DiagramType.SLD))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT);
                    assertThat(e.getHttpStatus()).isEqualTo(400);
                });
        assertThatThrownBy(() -> CoreSharedStorageService.diagramObjectKey("../escape", DiagramType.SLD))
                .isInstanceOfSatisfying(CoreSimulationException.class, e ->
                        assertThat(e.getHttpStatus()).isEqualTo(400));
    }

    @Test
    void readDiagramReturnsBytesWhenPresentAndEmptyWhenMissing(@TempDir Path storageRoot) throws IOException {
        CoreSharedStorageService storage = new CoreSharedStorageService(storageRoot);
        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"><text>Bus 1</text></svg>"
                .getBytes(StandardCharsets.UTF_8);
        String key = CoreSharedStorageService.diagramObjectKey(TASK_ID.toString(), DiagramType.SLD);
        Path file = storageRoot.resolve(key);
        Files.createDirectories(file.getParent());
        Files.write(file, svg);

        Optional<byte[]> loaded = storage.readDiagram(key);
        assertThat(loaded).isPresent();
        assertThat(loaded.get()).isEqualTo(svg);
        assertThat(storage.readBytes(key)).contains(svg);

        String missingKey = CoreSharedStorageService.diagramObjectKey(TASK_ID.toString(), DiagramType.NAD);
        assertThat(storage.readDiagram(missingKey)).isEmpty();
    }

    @Test
    void readDiagramRejectsUnsafeObjectKeys(@TempDir Path storageRoot) {
        CoreSharedStorageService storage = new CoreSharedStorageService(storageRoot);

        for (String unsafe : new String[]{"../escape.svg", "/etc/passwd", "simulation/../escape.svg",
                "simulation\\results\\x.svg", "%2e%2e/x.svg", "simulation/results//x.svg", ""}) {
            assertThatThrownBy(() -> storage.readDiagram(unsafe))
                    .as("unsafe key %s", unsafe)
                    .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT);
                        assertThat(e.getHttpStatus()).isEqualTo(400);
                        assertThat(e.getDetails()).containsEntry("field", "objectKey");
                    });
        }
        assertThatThrownBy(() -> storage.readDiagram(null))
                .isInstanceOf(CoreSimulationException.class);
    }
}
