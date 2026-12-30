// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.config.SimulationReplicaDiscovery;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sprint 4 (4.4.5) PBI-20 / AC-20-1 1:1 unit tests for DNS based replica discovery.
 */
class SimulationReplicaDiscoveryTest {

    private static final int DEFAULT_PORT = 28193;

    @Test
    void clusterModeResolvesDedupedInstancesFromDns() throws Exception {
        AtomicReference<String> seenHost = new AtomicReference<>();
        InetAddress a1 = InetAddress.getByAddress("sim-1", new byte[]{127, 0, 0, 1});
        InetAddress a2 = InetAddress.getByAddress("sim-2", new byte[]{(byte) 172, 18, 0, 5});
        SimulationReplicaDiscovery discovery = new SimulationReplicaDiscovery(
                Map.of("SC_SIM_CLUSTER_ENABLED", "true"), host -> {
                    seenHost.set(host);
                    return new InetAddress[]{a1, a2, a1};
                });

        assertThat(discovery.isClusterEnabled()).isTrue();
        assertThat(seenHost.get()).isEqualTo("simulation-service");
        List<String> urls = discovery.resolveUrls(new CoreSimulationProperties());
        assertThat(urls).containsExactly(
                "http://127.0.0.1:" + DEFAULT_PORT,
                "http://172.18.0.5:" + DEFAULT_PORT);
    }

    @Test
    void clusterModeHonoursCustomHostPortAndBracketsIpv6() throws Exception {
        InetAddress v6 = InetAddress.getByAddress("sim-v6",
                new byte[]{0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1});
        SimulationReplicaDiscovery discovery = new SimulationReplicaDiscovery(
                Map.of("SC_SIM_CLUSTER_ENABLED", "TRUE",
                        "SC_SIM_DISCOVERY_HOST", "sim-headless",
                        "SC_SIM_DISCOVERY_PORT", "29000"),
                host -> new InetAddress[]{v6});

        assertThat(discovery.getDiscoveryHost()).isEqualTo("sim-headless");
        assertThat(discovery.getDiscoveryPort()).isEqualTo(29000);
        assertThat(discovery.resolveUrls(new CoreSimulationProperties()))
                .containsExactly("http://[0:0:0:0:0:0:0:1]:29000");
    }

    @Test
    void emptyDnsNeverFallsBackToStaticUrlInClusterMode() throws Exception {
        CoreSimulationProperties props = new CoreSimulationProperties();
        props.setInternalUrl("http://static-host:28193");
        props.setInternalUrls("http://static-a:28193,http://static-b:28193");

        SimulationReplicaDiscovery failing = new SimulationReplicaDiscovery(
                Map.of("SC_SIM_CLUSTER_ENABLED", "true"), host -> {
                    throw new UnknownHostException(host);
                });
        assertThat(failing.resolveUrls(props)).isEmpty();

        SimulationReplicaDiscovery empty = new SimulationReplicaDiscovery(
                Map.of("SC_SIM_CLUSTER_ENABLED", "true"), host -> new InetAddress[0]);
        assertThat(empty.resolveUrls(props)).isEmpty();
    }

    @Test
    void invalidPortFallsBackToDefault() {
        SimulationReplicaDiscovery discovery = new SimulationReplicaDiscovery(
                Map.of("SC_SIM_CLUSTER_ENABLED", "true", "SC_SIM_DISCOVERY_PORT", "not-a-port"),
                host -> new InetAddress[0]);
        assertThat(discovery.getDiscoveryPort()).isEqualTo(DEFAULT_PORT);
    }

    @Test
    void nonClusterModeKeepsLegacyStaticResolution() {
        CoreSimulationProperties props = new CoreSimulationProperties();
        props.setInternalUrl("http://legacy-sim:28193/");
        props.setInternalUrls("http://legacy-a:28193, http://legacy-a:28193");
        SimulationReplicaDiscovery discovery = new SimulationReplicaDiscovery(Map.of());

        assertThat(discovery.isClusterEnabled()).isFalse();
        assertThat(discovery.resolveUrls(props))
                .containsExactly("http://legacy-a:28193");
        props.setInternalUrls("");
        assertThat(discovery.resolveUrls(props))
                .containsExactly("http://legacy-sim:28193");
    }
}
