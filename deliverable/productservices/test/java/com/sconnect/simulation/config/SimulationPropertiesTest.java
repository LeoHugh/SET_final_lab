package com.sconnect.simulation.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SimulationPropertiesTest {

    @Test
    void defaultTimeoutIsSixtyAndServiceVersionIs443() {
        SimulationProperties properties = new SimulationProperties();

        assertThat(properties.getTaskTimeoutSeconds()).isEqualTo(60);
        assertThat(properties.getServiceVersion()).isEqualTo("4.4.3");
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
}
