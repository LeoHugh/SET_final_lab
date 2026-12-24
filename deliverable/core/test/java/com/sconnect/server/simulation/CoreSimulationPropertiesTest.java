// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation;

import com.sconnect.server.simulation.config.CoreSimulationProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 1:1 unit tests for {@link CoreSimulationProperties} startup validation (PBI-12 / AC-12-9).
 */
class CoreSimulationPropertiesTest {

    @Test
    void validateRejectsOutOfRangeTaskTimeoutSeconds() {
        for (int invalid : new int[]{0, -1, 3601}) {
            CoreSimulationProperties properties = new CoreSimulationProperties();
            properties.setTaskTimeoutSeconds(invalid);

            assertThatThrownBy(properties::validate)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void validateAcceptsInRangeTaskTimeoutSeconds() {
        for (int valid : new int[]{1, 60, 3600}) {
            CoreSimulationProperties properties = new CoreSimulationProperties();
            properties.setTaskTimeoutSeconds(valid);

            assertThatCode(properties::validate).doesNotThrowAnyException();
            assertThat(properties.getTaskTimeoutSeconds()).isEqualTo(valid);
        }
    }

    @Test
    void defaultTimeoutIsSixtySecondsAndValid() {
        CoreSimulationProperties properties = new CoreSimulationProperties();
        assertThat(properties.getTaskTimeoutSeconds()).isEqualTo(60);
        assertThatCode(properties::validate).doesNotThrowAnyException();
    }
}
