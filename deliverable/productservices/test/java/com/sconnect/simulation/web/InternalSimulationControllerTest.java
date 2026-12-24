package com.sconnect.simulation.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sconnect.simulation.SimulationServiceApplication;
import com.sconnect.simulation.config.SimulationProperties;
import com.sconnect.simulation.service.BuiltInCaseService;
import com.sconnect.simulation.service.ModelValidationService;
import com.sconnect.simulation.service.SimTaskOrchestrator;
import com.sconnect.simulation.web.InternalTokenFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = SimulationServiceApplication.class)
@AutoConfigureMockMvc
@AutoConfigureObservability
class InternalSimulationControllerTest {

    private static final String TOKEN = "test-internal-token";
    private static final String TASK_ID = "2b9c9c33-0d4e-4f7f-9d8e-9c0a1b2c3d4e";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private static Path storageDirField;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws IOException {
        Path storageDir = Files.createTempDirectory("sim-controller-test");
        storageDirField = storageDir;
        registry.add("sc.sim.storage-dir", storageDir::toString);
        registry.add("sc.sim.internal-token", () -> TOKEN);
        registry.add("sc.sim.kafka.enabled", () -> "false");
        registry.add("spring.autoconfigure.exclude",
                () -> "org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration");
    }

    @Test
    void missingOrWrongInternalTokenIsRejectedWith401() throws Exception {
        mockMvc.perform(get("/internal/simulation/v1/engine").header("X-Trace-Id", "trace-401"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.simulationErrorCode").value("SIM-401-001"))
                .andExpect(jsonPath("$.retryable").value(false))
                .andExpect(jsonPath("$.traceId").value("trace-401"))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.details").isMap());

        mockMvc.perform(get("/internal/simulation/v1/engine").header("X-Internal-Token", "wrong-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.simulationErrorCode").value("SIM-401-001"));
    }

    @Test
    void engineReturnsContractMetadataAndExactlyFiveFeatureFlags() throws Exception {
        MvcResult result = mockMvc.perform(get("/internal/simulation/v1/engine")
                        .header("X-Internal-Token", TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceVersion").value("4.4.4"))
                .andExpect(jsonPath("$.powsyblVersion").value("7.5.0"))
                .andExpect(jsonPath("$.solverName").value("open-loadflow"))
                .andExpect(jsonPath("$.solverVersion").value("3.0.2"))
                .andExpect(jsonPath("$.jvmVersion").value("25"))
                .andExpect(jsonPath("$.supportedTaskTypes[0]").value("LOAD_FLOW"))
                .andExpect(jsonPath("$.supportedFormats[0]").value("XIIDM"))
                .andExpect(jsonPath("$.features.customModelUpload").value(false))
                .andExpect(jsonPath("$.features.loadFlow").value(true))
                .andExpect(jsonPath("$.features.n1SecurityAnalysis").value(false))
                .andExpect(jsonPath("$.features.diagram").value(false))
                .andExpect(jsonPath("$.features.cancel").value(false))
                .andReturn();

        JsonNode features = objectMapper.readTree(result.getResponse().getContentAsString()).get("features");
        assertThat(features.isObject()).isTrue();
        assertThat(features.size()).isEqualTo(5);
        assertThat(features.fieldNames()).toIterable()
                .containsExactlyInAnyOrder("customModelUpload", "loadFlow", "n1SecurityAnalysis", "diagram", "cancel");
    }

    @Test
    void builtInListReturnsThreeDescriptorsWithContractTopology() throws Exception {
        mockMvc.perform(get("/internal/simulation/v1/built-in").header("X-Internal-Token", TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].caseCode").value("IEEE_14"))
                .andExpect(jsonPath("$[0].format").value("XIIDM"))
                .andExpect(jsonPath("$[0].busCount").value(14))
                .andExpect(jsonPath("$[0].branchCount").value(20))
                .andExpect(jsonPath("$[0].generatorCount").value(5))
                .andExpect(jsonPath("$[1].caseCode").value("IEEE_30"))
                .andExpect(jsonPath("$[1].busCount").value(30))
                .andExpect(jsonPath("$[1].branchCount").value(41))
                .andExpect(jsonPath("$[1].generatorCount").value(6))
                .andExpect(jsonPath("$[2].caseCode").value("IEEE_118"))
                .andExpect(jsonPath("$[2].busCount").value(118))
                .andExpect(jsonPath("$[2].branchCount").value(186))
                .andExpect(jsonPath("$[2].generatorCount").value(54));
    }

    @Test
    void builtInXiidmMatchesDescriptorSha256AndUnknownCaseIs404() throws Exception {
        MvcResult descriptors = mockMvc.perform(get("/internal/simulation/v1/built-in")
                        .header("X-Internal-Token", TOKEN))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode list = objectMapper.readTree(descriptors.getResponse().getContentAsString());
        String expectedSha = list.get(0).get("sha256").asText();

        MvcResult xiidm = mockMvc.perform(get("/internal/simulation/v1/built-in/IEEE_14/xiidm")
                        .header("X-Internal-Token", TOKEN))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Model-Sha256", expectedSha))
                .andReturn();
        byte[] body = xiidm.getResponse().getContentAsByteArray();
        assertThat(body).isNotEmpty();
        assertThat(sha256Hex(body)).isEqualTo(expectedSha);

        mockMvc.perform(get("/internal/simulation/v1/built-in/IEEE_9/xiidm").header("X-Internal-Token", TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.simulationErrorCode").value("SIM-404-001"));
    }

    @Test
    void cancelReturns501WhileCancelFlagIsDisabled() throws Exception {
        mockMvc.perform(post("/internal/simulation/v1/tasks/" + TASK_ID + "/cancel")
                        .header("X-Internal-Token", TOKEN))
                .andExpect(status().isNotImplemented())
                .andExpect(jsonPath("$.simulationErrorCode").value("SIM-501-001"))
                .andExpect(jsonPath("$.retryable").value(false));
    }

    @Test
    void cancelWithoutInternalTokenIsRejectedWith401() throws Exception {
        mockMvc.perform(post("/internal/simulation/v1/tasks/" + TASK_ID + "/cancel"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.simulationErrorCode").value("SIM-401-001"));
    }

    private MockMvc standaloneCancelMvc(boolean cancelEnabled, SimTaskOrchestrator orchestrator) {
        SimulationProperties properties = new SimulationProperties();
        properties.setInternalToken(TOKEN);
        properties.setCancelEnabled(cancelEnabled);
        InternalSimulationController controller = new InternalSimulationController(
                properties,
                mock(BuiltInCaseService.class),
                orchestrator,
                mock(ModelValidationService.class));
        return MockMvcBuilders.standaloneSetup(controller)
                .addFilters(new InternalTokenFilter(properties, objectMapper))
                .build();
    }

    @Test
    void cancelReturns202WithRunningOrUnknownStateWhenCancelEnabled() throws Exception {
        SimTaskOrchestrator orchestrator = mock(SimTaskOrchestrator.class);
        String otherTaskId = "3c8d0d44-1e5f-4a80-ae9f-0d1b2c3d4e5f";
        when(orchestrator.requestCancel(TASK_ID)).thenReturn("RUNNING");
        when(orchestrator.requestCancel(otherTaskId)).thenReturn("UNKNOWN");
        MockMvc mvc = standaloneCancelMvc(true, orchestrator);

        mvc.perform(post("/internal/simulation/v1/tasks/" + TASK_ID + "/cancel")
                        .header("X-Internal-Token", TOKEN))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.taskId").value(TASK_ID))
                .andExpect(jsonPath("$.cancelRequested").value(true))
                .andExpect(jsonPath("$.state").value("RUNNING"))
                .andExpect(jsonPath("$.acceptedAt").isNotEmpty());
        verify(orchestrator).requestCancel(TASK_ID);

        mvc.perform(post("/internal/simulation/v1/tasks/" + otherTaskId + "/cancel")
                        .header("X-Internal-Token", TOKEN))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.taskId").value(otherTaskId))
                .andExpect(jsonPath("$.cancelRequested").value(true))
                .andExpect(jsonPath("$.state").value("UNKNOWN"))
                .andExpect(jsonPath("$.acceptedAt").isNotEmpty());
    }

    @Test
    void cancelReturns501WhenDisabledOnStandaloneEndpoint() throws Exception {
        SimTaskOrchestrator orchestrator = mock(SimTaskOrchestrator.class);
        MockMvc mvc = standaloneCancelMvc(false, orchestrator);

        mvc.perform(post("/internal/simulation/v1/tasks/" + TASK_ID + "/cancel")
                        .header("X-Internal-Token", TOKEN))
                .andExpect(status().isNotImplemented())
                .andExpect(jsonPath("$.simulationErrorCode").value("SIM-501-001"))
                .andExpect(jsonPath("$.retryable").value(false));
    }

    @Test
    void cancelStandaloneWithoutTokenIsRejectedWith401() throws Exception {
        MockMvc mvc = standaloneCancelMvc(true, mock(SimTaskOrchestrator.class));

        mvc.perform(post("/internal/simulation/v1/tasks/" + TASK_ID + "/cancel"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.simulationErrorCode").value("SIM-401-001"));
    }

    @Test
    void unknownTaskStatusReturns404Sim404002() throws Exception {
        mockMvc.perform(get("/internal/simulation/v1/tasks/" + TASK_ID + "/status")
                        .header("X-Internal-Token", TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.simulationErrorCode").value("SIM-404-002"))
                .andExpect(jsonPath("$.details.taskId").value(TASK_ID));
    }

    @Test
    void actuatorHealthExposesKluUp() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components.klu.status").value("UP"));
    }

    @Test
    void actuatorPrometheusExposesJvmHeapAndBoundedExecutorGauges() throws Exception {
        MvcResult res = mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andReturn();
        String body = res.getResponse().getContentAsString();
        assertThat(body).contains("jvm_memory_used_bytes");
        assertThat(body).contains("executor_active_threads");
        assertThat(body).contains("executor_queued_tasks");
        assertThat(body).contains("simulation-solver");
    }

    @Test
    void modelValidationReturns200WithElementSummaryForStoredXiidm() throws Exception {
        byte[] bytes = new BuiltInCaseService().findCase("IEEE_14").orElseThrow().xiidmBytes();
        String objectKey = "simulation/models/tenant-1/model-1/model.xiidm";
        Path target = storageDirField.resolve(objectKey);
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
        String sha = sha256Hex(bytes);

        String body = "{\"format\":\"XIIDM\",\"objectKey\":\"" + objectKey + "\",\"sha256\":\"" + sha + "\"}";
        mockMvc.perform(post("/internal/simulation/v1/models/validate")
                        .header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.busCount").value(14))
                .andExpect(jsonPath("$.branchCount").value(20))
                .andExpect(jsonPath("$.generatorCount").value(5))
                .andExpect(jsonPath("$.elementSummary.generatorIds.length()").value(5))
                .andExpect(jsonPath("$.elementSummary.loadIds").isArray())
                .andExpect(jsonPath("$.elementSummary.branchIds").isArray())
                .andExpect(jsonPath("$.elementSummary.transformerIds").isArray());
    }

    @Test
    void modelValidationReturns400WithFrozenCodeForTamperedOrIncompleteRequest() throws Exception {
        byte[] bytes = new BuiltInCaseService().findCase("IEEE_14").orElseThrow().xiidmBytes();
        String objectKey = "simulation/models/tenant-1/model-2/model.xiidm";
        Path target = storageDirField.resolve(objectKey);
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);

        String tampered = "{\"format\":\"XIIDM\",\"objectKey\":\"" + objectKey + "\",\"sha256\":\""
                + "0".repeat(64) + "\"}";
        mockMvc.perform(post("/internal/simulation/v1/models/validate")
                        .header("X-Internal-Token", TOKEN)
                        .header("X-Trace-Id", "trace-validate-400")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tampered))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.simulationErrorCode").value("SIM-400-003"))
                .andExpect(jsonPath("$.retryable").value(false))
                .andExpect(jsonPath("$.traceId").value("trace-validate-400"))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.details").isMap());

        String missingKey = "{\"format\":\"XIIDM\",\"sha256\":\"" + sha256Hex(bytes) + "\"}";
        mockMvc.perform(post("/internal/simulation/v1/models/validate")
                        .header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(missingKey))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.simulationErrorCode").value("SIM-400-003"))
                .andExpect(jsonPath("$.retryable").value(false));

        mockMvc.perform(post("/internal/simulation/v1/models/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.simulationErrorCode").value("SIM-401-001"));
    }

    private static String sha256Hex(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }
}
