package com.sconnect.simulation.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SimulationPropertiesTest {

    @Test
    void defaultTimeoutIsSixtyAndServiceVersionIs444() {
        SimulationProperties properties = new SimulationProperties();

        assertThat(properties.getTaskTimeoutSeconds()).isEqualTo(60);
        assertThat(properties.getMaxConcurrent()).isEqualTo(2);
        assertThat(properties.getQueueCapacity()).isEqualTo(10);
        assertThat(properties.getServiceVersion()).isEqualTo("4.4.4");
        assertThatCode(properties::validate).doesNotThrowAnyException();
    }

    @Test
    void timeoutBoundsOneSixtyAndThirtySixHundredAreValid() {
        for (int valid : new int[]{1, 60, 3600}) {
            SimulationProperties properties = new SimulationProperties();
            properties.setTaskTimeoutSeconds(valid);

            assertThatCode(properties::validate).doesNotThrowAnyException();
        }
    }

    @Test
    void timeoutOutOfRangeValuesFailValidation() {
        for (int invalid : new int[]{0, -1, 3601}) {
            SimulationProperties properties = new SimulationProperties();
            properties.setTaskTimeoutSeconds(invalid);

            assertThatThrownBy(properties::validate)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("SC_SIM_TASK_TIMEOUT_SECONDS")
                    .hasMessageContaining(String.valueOf(invalid));
        }
    }

    @Test
    void maxConcurrentBoundsAndOutOfRangeValidation() {
        for (int valid : new int[]{1, 2, 8}) {
            SimulationProperties properties = new SimulationProperties();
            properties.setMaxConcurrent(valid);
            assertThatCode(properties::validate).doesNotThrowAnyException();
        }
        for (int invalid : new int[]{0, -1, 9}) {
            SimulationProperties properties = new SimulationProperties();
            properties.setMaxConcurrent(invalid);
            assertThatThrownBy(properties::validate)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("SC_SIM_MAX_CONCURRENT");
        }
    }

    @Test
    void queueCapacityBoundsAndOutOfRangeValidation() {
        for (int valid : new int[]{1, 10, 50}) {
            SimulationProperties properties = new SimulationProperties();
            properties.setQueueCapacity(valid);
            assertThatCode(properties::validate).doesNotThrowAnyException();
        }
        for (int invalid : new int[]{0, -1, 51}) {
            SimulationProperties properties = new SimulationProperties();
            properties.setQueueCapacity(invalid);
            assertThatThrownBy(properties::validate)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("SC_SIM_QUEUE_CAPACITY");
        }
    }
}
