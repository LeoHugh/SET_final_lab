package com.sconnect.simulation;

import com.sconnect.simulation.config.SimulationProperties;
import com.sconnect.simulation.health.KluHealthIndicator;
import com.sconnect.simulation.kafka.SimTaskKafkaBridge;
import com.sconnect.simulation.service.BuiltInCaseService;
import com.sconnect.simulation.service.ModelValidationService;
import com.sconnect.simulation.service.NetworkModelLoader;
import com.sconnect.simulation.service.PowSyBlLoadFlowSolver;
import com.sconnect.simulation.service.SharedStorageService;
import com.sconnect.simulation.service.SimTaskOrchestrator;
import com.sconnect.simulation.web.InternalSimulationController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Startup context guard (NFR-05): the service context must wire every core bean without Kafka
 * auto-configuration, so missing configuration or broken bean wiring cannot escape to runtime.
 */
@SpringBootTest(classes = SimulationServiceApplication.class,
        properties = {
                "sc.sim.kafka.enabled=false",
                "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration",
                "sc.sim.internal-token=test-internal-token"
        })
class SimulationContextStartupTest {

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) throws IOException {
        Path storageDir = Files.createTempDirectory("sim-context-test");
        registry.add("sc.sim.storage-dir", storageDir::toString);
    }

    @Autowired
    private ApplicationContext context;

    @Autowired
    private SimulationProperties properties;

    @Test
    void contextLoadsWithAllCoreBeansAndKafkaDisabled() {
        assertThat(context.getBean(NetworkModelLoader.class)).isNotNull();
        assertThat(context.getBean(SharedStorageService.class)).isNotNull();
        assertThat(context.getBean(ModelValidationService.class)).isNotNull();
        assertThat(context.getBean(PowSyBlLoadFlowSolver.class)).isNotNull();
        assertThat(context.getBean(SimTaskOrchestrator.class)).isNotNull();
        assertThat(context.getBean(InternalSimulationController.class)).isNotNull();
        assertThat(context.getBean(BuiltInCaseService.class)).isNotNull();
        assertThat(context.getBean(KluHealthIndicator.class)).isNotNull();

        assertThat(context.getBeansOfType(SimTaskKafkaBridge.class)).isEmpty();
        assertThat(properties.isCustomModelEnabled()).isFalse();
        assertThat(properties.isAdjustmentsEnabled()).isFalse();
        assertThat(properties.getMaxConcurrent()).isEqualTo(2);
        assertThat(properties.getServiceVersion()).isEqualTo("4.4.3");
        assertThat(properties.getTaskTimeoutSeconds()).isEqualTo(60);
        assertThat(properties.getInternalToken()).isEqualTo("test-internal-token");
        assertThat(properties.getKafka().isEnabled()).isFalse();
    }

    @Test
    void builtInCasesAreAvailableAsSingletonBean() {
        BuiltInCaseService cases = context.getBean(BuiltInCaseService.class);

        assertThat(cases.listDescriptors()).hasSize(3);
        assertThat(cases.findCase("IEEE_14")).isPresent();
        assertThat(context.getBean(SimTaskOrchestrator.class)).isSameAs(context.getBean(SimTaskOrchestrator.class));
    }
}
