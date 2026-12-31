// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation;

import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.config.SimulationReplicaDiscovery;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 1:1 unit test for the bounded DNS resolution budget of {@link SimulationReplicaDiscovery}.
 */
class SimulationDiscoveryBudgetTest {

    @Test
    void blockingHostResolutionTimesOutWithinBudgetAndReturnsEmpty() {
        SimulationReplicaDiscovery discovery = new SimulationReplicaDiscovery(
                Map.of("SC_SIM_CLUSTER_ENABLED", "true"), host -> {
                    try {
                        Thread.sleep(3000L);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return new InetAddress[0];
                    }
                    return new InetAddress[]{InetAddress.getByAddress(new byte[]{127, 0, 0, 1})};
                });

        long startNanos = System.nanoTime();
        List<String> urls = discovery.resolveUrls(new CoreSimulationProperties());
        long elapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;

        assertThat(urls).isEmpty();
        assertThat(elapsedMillis).isLessThanOrEqualTo(1500L);
    }
}
