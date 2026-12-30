// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.config.SimulationReplicaDiscovery;
import com.sconnect.server.simulation.model.CoreSimulationException;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorCode;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Sprint 4 (4.4.5) PBI-20 / PBI-22 1:1 unit tests for dynamic replica discovery, per-node
 * load balancing, failover retry, 4xx pass-through and per-replica health/metrics scraping.
 */
class SimulationInternalClientTest {

    private static final String HEALTH_UP =
            "{\"status\":\"UP\",\"components\":{\"klu\":{\"status\":\"UP\"}}}";
    private static final String PROM =
            "executor_active_threads{pool=\"simulation-solver\"} 1.0\n"
                    + "executor_queued_tasks{pool=\"simulation-solver\"} 2.0\n"
                    + "jvm_memory_used_bytes{area=\"heap\",id=\"G1\"} 1024.0\n"
                    + "jvm_memory_max_bytes{area=\"heap\",id=\"G1\"} 4096.0\n";

    static final class StubHttpServer implements Closeable {
        private final ServerSocket serverSocket;
        private final Thread thread;
        private final AtomicInteger hits = new AtomicInteger();
        private final List<String> paths = new CopyOnWriteArrayList<>();
        private volatile Function<String, String> responder;

        record Reply(int status, String body) {
        }

        StubHttpServer(Function<String, Reply> responder) throws IOException {
            this.responder = path -> {
                Reply r = responder.apply(path);
                return r.status() + "\n" + r.body();
            };
            this.serverSocket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            this.thread = new Thread(this::serve, "stub-http-" + serverSocket.getLocalPort());
            this.thread.setDaemon(true);
            this.thread.start();
        }

        String baseUrl() {
            return "http://127.0.0.1:" + serverSocket.getLocalPort();
        }

        int hits() {
            return hits.get();
        }

        List<String> paths() {
            return paths;
        }

        private void serve() {
            while (!serverSocket.isClosed()) {
                try (Socket socket = serverSocket.accept()) {
                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(socket.getInputStream()));
                    String requestLine = reader.readLine();
                    if (requestLine == null) {
                        continue;
                    }
                    String path = "/";
                    String[] parts = requestLine.split(" ");
                    if (parts.length >= 2) {
                        path = parts[1];
                    }
                    String line;
                    int contentLength = 0;
                    while ((line = reader.readLine()) != null && !line.isEmpty()) {
                        if (line.toLowerCase().startsWith("content-length:")) {
                            contentLength = Integer.parseInt(line.substring(15).trim());
                        }
                    }
                    for (int i = 0; i < contentLength; i++) {
                        reader.read();
                    }
                    hits.incrementAndGet();
                    paths.add(path);
                    String raw = responder.apply(path);
                    int nl = raw.indexOf('\n');
                    int status = Integer.parseInt(raw.substring(0, nl));
                    String body = raw.substring(nl + 1);
                    byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    String head = "HTTP/1.1 " + status + " X\r\n"
                            + "Content-Type: application/json\r\n"
                            + "Content-Length: " + bytes.length + "\r\n"
                            + "Connection: close\r\n\r\n";
                    OutputStream out = socket.getOutputStream();
                    out.write(head.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    out.write(bytes);
                    out.flush();
                } catch (IOException e) {
                    if (!serverSocket.isClosed()) {
                        // client closed or server shutting down
                    }
                }
            }
        }

        @Override
        public void close() throws IOException {
            serverSocket.close();
            thread.interrupt();
        }
    }

    static final class FixedDiscovery extends SimulationReplicaDiscovery {
        private final List<String> urls;

        FixedDiscovery(List<String> urls) {
            super(Map.of("SC_SIM_CLUSTER_ENABLED", "true"));
            this.urls = urls;
        }

        @Override
        public List<String> resolveUrls(CoreSimulationProperties properties) {
            return urls;
        }
    }

    private static SimulationInternalClient client(CoreSimulationProperties props, List<String> urls) {
        return new SimulationInternalClient(props, new FixedDiscovery(urls),
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(400)).build());
    }

    @Test
    void roundRobinSpreadsCallsAcrossDiscoveredReplicas() throws Exception {
        try (StubHttpServer a = new StubHttpServer(p -> new StubHttpServer.Reply(200, "[]"));
             StubHttpServer b = new StubHttpServer(p -> new StubHttpServer.Reply(200, "[]"))) {
            CoreSimulationProperties props = new CoreSimulationProperties();
            SimulationInternalClient client = client(props, List.of(a.baseUrl(), b.baseUrl()));

            for (int i = 0; i < 4; i++) {
                assertThat(client.listBuiltIn()).isEmpty();
            }
            assertThat(a.hits()).isEqualTo(2);
            assertThat(b.hits()).isEqualTo(2);
            assertThat(client.replicaUrls()).hasSize(2);
        }
    }

    @Test
    void failsOverToNextReplicaOn5xxAndTransportError() throws Exception {
        try (StubHttpServer a = new StubHttpServer(p -> new StubHttpServer.Reply(503, "busy"));
             StubHttpServer b = new StubHttpServer(p -> new StubHttpServer.Reply(200, "[]"))) {
            SimulationInternalClient client = client(new CoreSimulationProperties(),
                    List.of(a.baseUrl(), b.baseUrl()));
            assertThat(client.listBuiltIn()).isEmpty();
            assertThat(a.hits()).isEqualTo(1);
            assertThat(b.hits()).isEqualTo(1);
        }
        // transport failure on first replica fails over to healthy second replica
        try (StubHttpServer b = new StubHttpServer(p -> new StubHttpServer.Reply(200, "[]"))) {
            String deadUrl = "http://127.0.0.1:1";
            SimulationInternalClient client = client(new CoreSimulationProperties(),
                    List.of(deadUrl, b.baseUrl()));
            assertThat(client.listBuiltIn()).isEmpty();
            assertThat(b.hits()).isEqualTo(1);
        }
    }

    @Test
    void doesNotSwallowOrRetryValid4xxResponses() throws Exception {
        try (StubHttpServer a = new StubHttpServer(p -> new StubHttpServer.Reply(404, "missing"));
             StubHttpServer b = new StubHttpServer(p -> new StubHttpServer.Reply(200, "[]"))) {
            SimulationInternalClient client = client(new CoreSimulationProperties(),
                    List.of(a.baseUrl(), b.baseUrl()));
            assertThatThrownBy(() -> client.fetchBuiltInXiidm("UNKNOWN"))
                    .isInstanceOf(CoreSimulationException.class)
                    .satisfies(e -> assertThat(((CoreSimulationException) e).getHttpStatus()).isEqualTo(404));
            assertThat(a.hits()).isEqualTo(1);
            assertThat(b.hits()).isZero();
        }
    }

    @Test
    void validateModel400IsReturnedWithoutFailover() throws Exception {
        try (StubHttpServer a = new StubHttpServer(p -> new StubHttpServer.Reply(400, "bad"));
             StubHttpServer b = new StubHttpServer(p -> new StubHttpServer.Reply(200, "{}"))) {
            SimulationInternalClient client = client(new CoreSimulationProperties(),
                    List.of(a.baseUrl(), b.baseUrl()));
            assertThatThrownBy(() -> client.validateModel("XIIDM", "k", "sha"))
                    .isInstanceOf(CoreSimulationException.class)
                    .satisfies(e -> assertThat(((CoreSimulationException) e).getSimulationErrorCode())
                            .isEqualTo(SimulationErrorCode.INVALID_MODEL_FILE));
            assertThat(b.hits()).isZero();
        }
    }

    @Test
    void emptyDiscoveryFailsFastWithoutStaticFallback() throws Exception {
        try (StubHttpServer staticServer = new StubHttpServer(p -> new StubHttpServer.Reply(200, "[]"))) {
            CoreSimulationProperties props = new CoreSimulationProperties();
            props.setInternalUrl(staticServer.baseUrl());
            props.setInternalUrls(staticServer.baseUrl());
            SimulationInternalClient client = client(props, List.of());

            assertThat(client.discoveredReplicaUrls()).isEmpty();
            assertThat(client.healthyReplicaCount()).isZero();
            assertThatThrownBy(client::assertHealthy)
                    .isInstanceOf(CoreSimulationException.class)
                    .satisfies(e -> assertThat(((CoreSimulationException) e).getSimulationErrorCode())
                            .isEqualTo(SimulationErrorCode.SERVICE_UNAVAILABLE));
            assertThat(staticServer.hits()).isZero();
        }
    }

    @Test
    void healthAndMetricsReportEveryDiscoveredReplicaIndividually() throws Exception {
        try (StubHttpServer up = new StubHttpServer(p -> {
            if (p.contains("/actuator/health")) {
                return new StubHttpServer.Reply(200, HEALTH_UP);
            }
            if (p.contains("/actuator/prometheus")) {
                return new StubHttpServer.Reply(200, PROM);
            }
            return new StubHttpServer.Reply(404, "");
        }); StubHttpServer down = new StubHttpServer(p -> new StubHttpServer.Reply(503, ""))) {
            SimulationInternalClient client = client(new CoreSimulationProperties(),
                    List.of(up.baseUrl(), down.baseUrl()));

            assertThat(client.healthyReplicaCount()).isEqualTo(1);
            List<SimulationInternalClient.ReplicaMetricsSnapshot> snaps = client.scrapeReplicaMetrics();
            assertThat(snaps).hasSize(2);
            assertThat(snaps.get(0).status()).isEqualTo("UP");
            assertThat(snaps.get(0).activeThreads()).isEqualTo(1);
            assertThat(snaps.get(0).queuedTasks()).isEqualTo(2);
            assertThat(snaps.get(1).status()).isEqualTo("DOWN");
            assertThat(snaps.get(0).replicaId()).isNotEqualTo(snaps.get(1).replicaId());
            assertThat(snaps.get(0).baseUrl()).isEqualTo(up.baseUrl());
            assertThat(snaps.get(1).baseUrl()).isEqualTo(down.baseUrl());
        }
    }

    @Test
    void cancelBroadcastsToAllDiscoveredReplicas() throws Exception {
        try (StubHttpServer a = new StubHttpServer(p -> new StubHttpServer.Reply(200, "{}"));
             StubHttpServer b = new StubHttpServer(p -> new StubHttpServer.Reply(200, "{}"))) {
            SimulationInternalClient client = client(new CoreSimulationProperties(),
                    List.of(a.baseUrl(), b.baseUrl()));
            client.cancelTask(java.util.UUID.randomUUID());
            assertThat(a.hits()).isEqualTo(1);
            assertThat(b.hits()).isEqualTo(1);
        }
    }
}
