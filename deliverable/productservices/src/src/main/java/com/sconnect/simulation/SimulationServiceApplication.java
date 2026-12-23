package com.sconnect.simulation;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;

@SpringBootApplication
@ConfigurationPropertiesScan
public class SimulationServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(SimulationServiceApplication.class, args);
    }

    /**
     * Kafka is enabled by default; tests can switch it off via {@code sc.sim.kafka.enabled=false}.
     */
    @Configuration
    @EnableKafka
    @ConditionalOnProperty(name = "sc.sim.kafka.enabled", havingValue = "true", matchIfMissing = true)
    static class KafkaConfiguration {
    }
}
