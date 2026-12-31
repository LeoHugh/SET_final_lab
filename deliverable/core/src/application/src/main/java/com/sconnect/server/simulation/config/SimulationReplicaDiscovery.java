// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Sprint 4 (4.4.5) PBI-20 / AC-20-1: Docker DNS based discovery of simulation-service replicas.
 *
 * <p>When {@code SC_SIM_CLUSTER_ENABLED=true} the static {@code simulation.internal-url(s)} values are
 * ignored completely (never used as a fallback when DNS yields no address) and replicas are resolved on
 * demand through {@link InetAddress#getAllByName(String)} using {@code SC_SIM_DISCOVERY_HOST} /
 * {@code SC_SIM_DISCOVERY_PORT} (defaults {@code simulation-service:28193}). DNS caching is governed by
 * the JVM launch flags on the host. When cluster mode is disabled the legacy static resolution is
 * preserved unchanged.</p>
 */
public class SimulationReplicaDiscovery {

    public static final String ENV_CLUSTER_ENABLED = "SC_SIM_CLUSTER_ENABLED";
    public static final String ENV_DISCOVERY_HOST = "SC_SIM_DISCOVERY_HOST";
    public static final String ENV_DISCOVERY_PORT = "SC_SIM_DISCOVERY_PORT";
    public static final String DEFAULT_DISCOVERY_HOST = "simulation-service";
    public static final int DEFAULT_DISCOVERY_PORT = 28193;

    private static final Logger log = LoggerFactory.getLogger(SimulationReplicaDiscovery.class);
    private static final long RESOLVE_TIMEOUT_MS = 400L;
    private static final ThreadPoolExecutor RESOLVER_POOL = new ThreadPoolExecutor(
            4, 4, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(128), runnable -> {
                Thread thread = new Thread(runnable, "simulation-dns-resolver");
                thread.setDaemon(true);
                return thread;
            });

    @FunctionalInterface
    public interface HostResolver {
        InetAddress[] resolveAll(String host) throws UnknownHostException;
    }

    private final boolean clusterEnabled;
    private final String discoveryHost;
    private final int discoveryPort;
    private final HostResolver hostResolver;

    public SimulationReplicaDiscovery() {
        this(System.getenv(), InetAddress::getAllByName);
    }

    public SimulationReplicaDiscovery(Map<String, String> env) {
        this(env, InetAddress::getAllByName);
    }

    public SimulationReplicaDiscovery(Map<String, String> env, HostResolver hostResolver) {
        this.clusterEnabled = env != null && "true".equalsIgnoreCase(trimToEmpty(env.get(ENV_CLUSTER_ENABLED)));
        String host = env == null ? null : env.get(ENV_DISCOVERY_HOST);
        this.discoveryHost = host == null || host.isBlank() ? DEFAULT_DISCOVERY_HOST : host.trim();
        int port = DEFAULT_DISCOVERY_PORT;
        String portRaw = env == null ? null : env.get(ENV_DISCOVERY_PORT);
        if (portRaw != null && !portRaw.isBlank()) {
            try {
                int parsed = Integer.parseInt(portRaw.trim());
                if (parsed > 0 && parsed <= 65535) {
                    port = parsed;
                }
            } catch (NumberFormatException ignored) {
                log.warn("Ignoring invalid {} value; using default {}", ENV_DISCOVERY_PORT, DEFAULT_DISCOVERY_PORT);
            }
        }
        this.discoveryPort = port;
        this.hostResolver = hostResolver == null ? InetAddress::getAllByName : hostResolver;
    }

    public boolean isClusterEnabled() {
        return clusterEnabled;
    }

    public String getDiscoveryHost() {
        return discoveryHost;
    }

    public int getDiscoveryPort() {
        return discoveryPort;
    }

    /**
     * Resolves the current simulation-service replica base URLs.
     * Cluster mode returns only DNS-resolved instances (deduplicated, never the static URL);
     * non-cluster mode returns the legacy configured static URLs.
     */
    public List<String> resolveUrls(CoreSimulationProperties properties) {
        if (!clusterEnabled) {
            return properties == null ? List.of() : properties.resolvedInternalUrls();
        }
        Set<String> urls = new LinkedHashSet<>();
        InetAddress[] addresses;
        Future<InetAddress[]> future;
        try {
            future = RESOLVER_POOL.submit(() -> hostResolver.resolveAll(discoveryHost));
        } catch (RuntimeException e) {
            log.warn("Simulation service discovery rejected for {}:{}: {}",
                    discoveryHost, discoveryPort, e.getMessage());
            return List.of();
        }
        try {
            addresses = future.get(RESOLVE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            log.warn("Simulation service discovery timed out for {}:{} after {} ms",
                    discoveryHost, discoveryPort, RESOLVE_TIMEOUT_MS);
            return List.of();
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            log.warn("Simulation service discovery interrupted for {}:{}",
                    discoveryHost, discoveryPort);
            return List.of();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            log.warn("Simulation service discovery failed for {}:{}: {}",
                    discoveryHost, discoveryPort, String.valueOf(cause.getMessage()));
            return List.of();
        } catch (RuntimeException e) {
            future.cancel(true);
            log.warn("Simulation service discovery failed for {}:{}: {}",
                    discoveryHost, discoveryPort, e.getMessage());
            return List.of();
        }
        if (addresses == null) {
            return List.of();
        }
        for (InetAddress address : addresses) {
            if (address == null) {
                continue;
            }
            String literal = address.getHostAddress();
            if (literal == null || literal.isBlank()) {
                continue;
            }
            if (literal.indexOf(':') >= 0 && !literal.startsWith("[")) {
                literal = "[" + literal + "]";
            }
            urls.add("http://" + literal + ":" + discoveryPort);
        }
        return List.copyOf(new ArrayList<>(urls));
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}
