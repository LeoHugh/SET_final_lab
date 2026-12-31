// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.model.CoreSimulationContracts.DiagramType;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorCode;
import com.sconnect.server.simulation.model.CoreSimulationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Sprint 4 (4.4.5) unit tests for {@link CoreSharedStorageService}: cluster (Redis) write/read/delete
 * of model, result and diagram objects, key validation, missing-object exceptions and fail-closed
 * behavior, plus the single-node filesystem layout.
 */
class CoreSharedStorageServiceClusterStorageTest {

    private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID MODEL_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID TASK_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    private static SimulationSharedRedisClient enabledRedis() {
        SimulationSharedRedisClient redis = mock(SimulationSharedRedisClient.class);
        when(redis.isEnabled()).thenReturn(true);
        return redis;
    }

    private static CoreSharedStorageService clusterStorage(SimulationSharedRedisClient redis) {
        return new CoreSharedStorageService(null, redis, true);
    }

    // --- key layout and validation ---

    @Test
    void modelObjectKeyResolvesFrozenFormatsAndRejectsUnsupported() {
        assertThat(CoreSharedStorageService.modelObjectKey(TENANT_ID, MODEL_ID))
                .isEqualTo("simulation/models/" + TENANT_ID + "/" + MODEL_ID + "/model.xiidm");
        assertThat(CoreSharedStorageService.modelObjectKey(TENANT_ID, MODEL_ID, "xiidm"))
                .isEqualTo("simulation/models/" + TENANT_ID + "/" + MODEL_ID + "/model.xiidm");
        assertThat(CoreSharedStorageService.modelObjectKey(TENANT_ID, MODEL_ID, "IEEE_CDF"))
                .endsWith("/model.cdf");
        assertThat(CoreSharedStorageService.modelObjectKey(TENANT_ID, MODEL_ID, "CDF"))
                .endsWith("/model.cdf");
        assertThat(CoreSharedStorageService.modelObjectKey(TENANT_ID, MODEL_ID, "MATPOWER"))
                .endsWith("/model.m");
        assertThat(CoreSharedStorageService.modelObjectKey(TENANT_ID, MODEL_ID, "m"))
                .endsWith("/model.m");

        assertThatThrownBy(() -> CoreSharedStorageService.modelObjectKey(null, MODEL_ID))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT);
                    assertThat(e.getHttpStatus()).isEqualTo(400);
                });
        assertThatThrownBy(() -> CoreSharedStorageService.modelObjectKey(TENANT_ID, null))
                .isInstanceOf(CoreSimulationException.class);
        assertThatThrownBy(() -> CoreSharedStorageService.modelObjectKey(TENANT_ID, MODEL_ID, "pwb"))
                .isInstanceOfSatisfying(CoreSimulationException.class, e ->
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.UNSUPPORTED_MODEL_FORMAT));
        assertThatThrownBy(() -> CoreSharedStorageService.modelObjectKey(TENANT_ID, MODEL_ID, null))
                .isInstanceOfSatisfying(CoreSimulationException.class, e ->
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.UNSUPPORTED_MODEL_FORMAT));
    }

    @Test
    void resultObjectKeyValidatesSafeIdentifier() {
        assertThat(CoreSharedStorageService.resultObjectKey(TASK_ID.toString()))
                .isEqualTo("simulation/results/" + TASK_ID + "/result.json");
        assertThatThrownBy(() -> CoreSharedStorageService.resultObjectKey(null))
                .isInstanceOfSatisfying(CoreSimulationException.class, e ->
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT));
        assertThatThrownBy(() -> CoreSharedStorageService.resultObjectKey("../etc"))
                .isInstanceOf(CoreSimulationException.class);
    }

    @Test
    void validateObjectKeyRejectsUnsafeInput() {
        CoreSharedStorageService.validateObjectKey("simulation/results/x/result.json");
        for (String unsafe : new String[]{null, "", "   ", "/abs/path", "a\\b", "a/%2e%2e/b",
                "simulation/../x", "simulation//x", "simulation/./x", "simulation/results/x\0y"}) {
            assertThatThrownBy(() -> CoreSharedStorageService.validateObjectKey(unsafe))
                    .as("unsafe key %s", unsafe)
                    .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT);
                        assertThat(e.getDetails()).containsEntry("field", "objectKey");
                    });
        }
    }

    @Test
    void sha256HexMatchesDigest() {
        assertThat(CoreSharedStorageService.sha256Hex("abc".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    // --- cluster mode (Redis) ---

    @Test
    void clusterModeWritesReadsAndDeletesModelResultAndDiagram() {
        SimulationSharedRedisClient redis = enabledRedis();
        CoreSharedStorageService storage = clusterStorage(redis);
        assertThat(storage.isClusterMode()).isTrue();

        byte[] modelBytes = "<model/>".getBytes(StandardCharsets.UTF_8);
        CoreSharedStorageService.StoredModel stored = storage.writeModel(TENANT_ID, MODEL_ID, modelBytes);
        String modelKey = CoreSharedStorageService.modelObjectKey(TENANT_ID, MODEL_ID);
        assertThat(stored.objectKey()).isEqualTo(modelKey);
        assertThat(stored.sizeBytes()).isEqualTo(modelBytes.length);
        assertThat(stored.sha256()).isEqualTo(CoreSharedStorageService.sha256Hex(modelBytes));
        verify(redis).setBytes(modelKey, modelBytes);

        byte[] resultBytes = "{\"status\":\"SUCCEEDED\"}".getBytes(StandardCharsets.UTF_8);
        String resultKey = CoreSharedStorageService.resultObjectKey(TASK_ID.toString());
        storage.write(resultKey, resultBytes);
        verify(redis).setBytes(resultKey, resultBytes);
        when(redis.getBytes(resultKey)).thenReturn(resultBytes);
        assertThat(storage.readResult(TASK_ID.toString())).isEqualTo(resultBytes);
        assertThat(storage.readResultText(TASK_ID.toString())).isEqualTo("{\"status\":\"SUCCEEDED\"}");

        byte[] svg = "<svg/>".getBytes(StandardCharsets.UTF_8);
        String diagramKey = CoreSharedStorageService.diagramObjectKey(TASK_ID.toString(), DiagramType.NAD);
        storage.write(diagramKey, svg);
        when(redis.getBytes(diagramKey)).thenReturn(svg);
        assertThat(storage.readDiagram(diagramKey)).contains(svg);

        when(redis.exists(resultKey)).thenReturn(true);
        assertThat(storage.exists(resultKey)).isTrue();

        when(redis.delete(resultKey)).thenReturn(true);
        assertThat(storage.delete(resultKey)).isTrue();
        storage.deleteObject(diagramKey);
        verify(redis).delete(diagramKey);
    }

    @Test
    void clusterModeIssuesFrozenRedisCommandsForMissingObjects() {
        SimulationSharedRedisClient redis = enabledRedis();
        CoreSharedStorageService storage = clusterStorage(redis);
        String resultKey = CoreSharedStorageService.resultObjectKey(TASK_ID.toString());
        when(redis.getBytes(resultKey)).thenReturn(null);
        when(redis.exists(resultKey)).thenReturn(false);
        when(redis.delete(resultKey)).thenReturn(false);

        assertThat(storage.readBytes(resultKey)).isEmpty();
        assertThat(storage.exists(resultKey)).isFalse();
        assertThat(storage.delete(resultKey)).isFalse();
        assertThatThrownBy(() -> storage.readResult(TASK_ID.toString()))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.RESULT_NOT_FOUND);
                    assertThat(e.getHttpStatus()).isEqualTo(404);
                    assertThat(e.getDetails()).containsEntry("taskId", TASK_ID.toString());
                });
    }

    @Test
    void clusterModeFailsClosedWhenRedisThrows() {
        SimulationSharedRedisClient redis = enabledRedis();
        CoreSharedStorageService storage = clusterStorage(redis);
        String key = CoreSharedStorageService.resultObjectKey(TASK_ID.toString());
        IllegalStateException boom = new IllegalStateException("sim-redis unavailable: down");
        doThrow(boom).when(redis).setBytes(anyString(), any());
        when(redis.getBytes(anyString())).thenThrow(boom);
        when(redis.exists(anyString())).thenThrow(boom);
        when(redis.delete(anyString())).thenThrow(boom);

        assertThatThrownBy(() -> storage.write(key, new byte[]{1}))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.SERVICE_UNAVAILABLE);
                    assertThat(e.getHttpStatus()).isEqualTo(503);
                    assertThat(e.isRetryable()).isTrue();
                    assertThat(e.getDetails()).containsEntry("objectKey", key);
                });
        assertThatThrownBy(() -> storage.readBytes(key))
                .isInstanceOfSatisfying(CoreSimulationException.class, e ->
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.SERVICE_UNAVAILABLE));
        assertThatThrownBy(() -> storage.exists(key))
                .isInstanceOfSatisfying(CoreSimulationException.class, e ->
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.SERVICE_UNAVAILABLE));
        assertThatThrownBy(() -> storage.delete(key))
                .isInstanceOfSatisfying(CoreSimulationException.class, e ->
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.SERVICE_UNAVAILABLE));
        assertThatThrownBy(() -> storage.writeModel(TENANT_ID, MODEL_ID, new byte[]{1}))
                .isInstanceOf(CoreSimulationException.class);
    }

    @Test
    void clusterModeFailsClosedWhenRedisDisabledOrMissing() {
        SimulationSharedRedisClient disabled = mock(SimulationSharedRedisClient.class);
        when(disabled.isEnabled()).thenReturn(false);
        CoreSharedStorageService storage = clusterStorage(disabled);
        String key = CoreSharedStorageService.resultObjectKey(TASK_ID.toString());

        assertThatThrownBy(() -> storage.readBytes(key))
                .isInstanceOfSatisfying(CoreSimulationException.class, e ->
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.SERVICE_UNAVAILABLE));

        CoreSharedStorageService withoutRedis = new CoreSharedStorageService(null, null, true);
        assertThatThrownBy(() -> withoutRedis.exists(key))
                .isInstanceOfSatisfying(CoreSimulationException.class, e ->
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.SERVICE_UNAVAILABLE));
        verify(disabled, never()).getBytes(anyString());
    }

    @Test
    void clusterModeDisablesSharedDirectory() {
        SimulationSharedRedisClient redis = enabledRedis();
        CoreSharedStorageService storage = clusterStorage(redis);
        String key = CoreSharedStorageService.resultObjectKey(TASK_ID.toString());

        assertThatThrownBy(storage::root)
                .isInstanceOfSatisfying(CoreSimulationException.class, e ->
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INTERNAL_ERROR));
        assertThatThrownBy(() -> storage.resolve(key))
                .isInstanceOfSatisfying(CoreSimulationException.class, e ->
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INTERNAL_ERROR));
    }

    @Test
    void clusterModeDelegatesCloseToRedisClient() {
        SimulationSharedRedisClient redis = enabledRedis();
        CoreSharedStorageService storage = clusterStorage(redis);
        storage.close();
        verify(redis).close();
    }

    @Test
    void clusterFlagComesFromEnvironmentOrProperties(@TempDir Path storageRoot) {
        Map<String, String> env = new HashMap<>();
        env.put(SimulationSharedRedisClient.ENV_CLUSTER_ENABLED, "true");
        env.put(SimulationSharedRedisClient.ENV_REDIS_HOST, "127.0.0.1");
        env.put(SimulationSharedRedisClient.ENV_REDIS_PORT, "1");
        env.put(SimulationSharedRedisClient.ENV_REDIS_TIMEOUT_MS, "120");
        CoreSimulationProperties props = new CoreSimulationProperties();
        props.setStorageDir(storageRoot.toString());
        CoreSharedStorageService fromEnv = new CoreSharedStorageService(props, env);
        assertThat(fromEnv.isClusterMode()).isTrue();
        assertThatThrownBy(fromEnv::root).isInstanceOf(CoreSimulationException.class);
        fromEnv.close();

        CoreSimulationProperties clusterProps = new CoreSimulationProperties();
        clusterProps.setClusterEnabled(true);
        clusterProps.setRedisHost("   ");
        clusterProps.setRedisPort(0);
        clusterProps.setRedisTimeoutMs(0);
        CoreSharedStorageService fromProps = new CoreSharedStorageService(clusterProps, Map.of());
        assertThat(fromProps.isClusterMode()).isTrue();
        fromProps.close();

        CoreSimulationProperties fileProps = new CoreSimulationProperties();
        fileProps.setStorageDir(storageRoot.toString());
        CoreSharedStorageService fileStorage = new CoreSharedStorageService(fileProps, Map.of());
        assertThat(fileStorage.isClusterMode()).isFalse();
        assertThat(fileStorage.root()).isEqualTo(storageRoot.toAbsolutePath().normalize());
    }

    // --- single-node (filesystem) mode ---

    @Test
    void singleNodeRoundTripsModelResultAndDiagramOnDisk(@TempDir Path storageRoot) {
        CoreSharedStorageService storage = new CoreSharedStorageService(storageRoot);
        assertThat(storage.isClusterMode()).isFalse();
        assertThat(storage.root()).isEqualTo(storageRoot.toAbsolutePath().normalize());

        byte[] modelBytes = "<model/>".getBytes(StandardCharsets.UTF_8);
        CoreSharedStorageService.StoredModel stored = storage.writeModel(TENANT_ID, MODEL_ID, modelBytes);
        assertThat(stored.sizeBytes()).isEqualTo(modelBytes.length);
        assertThat(storage.exists(stored.objectKey())).isTrue();
        assertThat(storage.readBytes(stored.objectKey())).contains(modelBytes);

        byte[] resultBytes = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
        String resultKey = CoreSharedStorageService.resultObjectKey(TASK_ID.toString());
        storage.write(resultKey, resultBytes);
        assertThat(storage.readResult(TASK_ID.toString())).isEqualTo(resultBytes);
        assertThat(storage.readResultText(TASK_ID.toString())).isEqualTo("{\"ok\":true}");

        String diagramKey = CoreSharedStorageService.diagramObjectKey(TASK_ID.toString(), DiagramType.SLD);
        byte[] svg = "<svg/>".getBytes(StandardCharsets.UTF_8);
        storage.write(diagramKey, svg);
        assertThat(storage.readDiagram(diagramKey)).contains(svg);

        assertThat(storage.delete(resultKey)).isTrue();
        assertThat(storage.delete(resultKey)).isFalse();
        storage.deleteObject(diagramKey);
        assertThat(storage.exists(diagramKey)).isFalse();
    }

    @Test
    void singleNodeMissingResultRaisesResultNotFound(@TempDir Path storageRoot) {
        CoreSharedStorageService storage = new CoreSharedStorageService(storageRoot);
        assertThatThrownBy(() -> storage.readResult(TASK_ID.toString()))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.RESULT_NOT_FOUND);
                    assertThat(e.getHttpStatus()).isEqualTo(404);
                });
        String key = CoreSharedStorageService.resultObjectKey(TASK_ID.toString());
        assertThat(storage.readBytes(key)).isEmpty();
        assertThat(storage.exists(key)).isFalse();
        assertThat(storage.delete(key)).isFalse();
    }

    @Test
    void singleNodeRejectsUnsafeKeysPathsAndInvalidContent(@TempDir Path storageRoot) throws Exception {
        CoreSharedStorageService storage = new CoreSharedStorageService(storageRoot);

        assertThatThrownBy(() -> storage.resolve("../escape.json"))
                .isInstanceOfSatisfying(CoreSimulationException.class, e ->
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_ARGUMENT));
        assertThatThrownBy(() -> storage.write("simulation/../escape.json", new byte[]{1}))
                .isInstanceOf(CoreSimulationException.class);
        assertThatThrownBy(() -> storage.write(CoreSharedStorageService.resultObjectKey(TASK_ID.toString()), null))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INTERNAL_ERROR);
                    assertThat(e.getHttpStatus()).isEqualTo(500);
                });
        assertThatThrownBy(() -> storage.writeModel(TENANT_ID, MODEL_ID, null))
                .isInstanceOfSatisfying(CoreSimulationException.class, e -> {
                    assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.INVALID_MODEL_FILE);
                    assertThat(e.getDetails()).containsEntry("modelId", MODEL_ID);
                });
        assertThatThrownBy(() -> storage.writeModel(TENANT_ID, MODEL_ID, "pwb", new byte[]{1}))
                .isInstanceOfSatisfying(CoreSimulationException.class, e ->
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.UNSUPPORTED_MODEL_FORMAT));

        // A directory at the target key is not a readable regular file.
        String key = CoreSharedStorageService.resultObjectKey(TASK_ID.toString());
        Path target = storage.resolve(key);
        Files.createDirectories(target);
        assertThat(storage.readBytes(key)).isEmpty();
        assertThatThrownBy(() -> storage.readResult(TASK_ID.toString()))
                .isInstanceOfSatisfying(CoreSimulationException.class, e ->
                        assertThat(e.getSimulationErrorCode()).isEqualTo(SimulationErrorCode.RESULT_NOT_FOUND));
    }
}
