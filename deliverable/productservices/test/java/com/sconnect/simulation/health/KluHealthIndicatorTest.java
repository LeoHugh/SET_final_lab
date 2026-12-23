package com.sconnect.simulation.health;

import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.Status;

import static org.assertj.core.api.Assertions.assertThat;

class KluHealthIndicatorTest {

    @Test
    void kluNativeLibraryLoadsAndLinearSolveSucceeds() {
        Health health = new KluHealthIndicator().health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry("klu", "UP");
        assertThat(health.getDetails()).containsEntry("nativeLibrary", "loaded");
    }
}
