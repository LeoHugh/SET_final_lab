// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.common.data.id.CustomerId;
import com.sconnect.server.common.data.security.Authority;
import org.junit.jupiter.api.Test;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sprint 4 (4.4.5) PBI-21 / AC-21-2 1:1 unit tests for the dedicated sim-redis shared authority
 * store used for cross-core revocation markers and prior-customer restoration.
 */
class SimulationSharedAuthorityStoreTest {

    private static final class FakeRedis implements Closeable {
        private final ServerSocket serverSocket;
        private final Thread thread;
        private final Map<String, String> data = new ConcurrentHashMap<>();

        FakeRedis() throws IOException {
            this.serverSocket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            this.thread = new Thread(this::loop, "fake-sim-redis");
            this.thread.setDaemon(true);
            this.thread.start();
        }

        int port() {
            return serverSocket.getLocalPort();
        }

        private void loop() {
            while (!serverSocket.isClosed()) {
                try {
                    Socket socket = serverSocket.accept();
                    Thread handler = new Thread(() -> serve(socket), "fake-sim-redis-conn");
                    handler.setDaemon(true);
                    handler.start();
                } catch (IOException e) {
                    if (serverSocket.isClosed()) {
                        return;
                    }
                }
            }
        }

        private void serve(Socket socket) {
            try (Socket s = socket) {
                InputStream in = new BufferedInputStream(s.getInputStream());
                OutputStream out = s.getOutputStream();
                while (true) {
                    String[] args = readCommand(in);
                    if (args == null) {
                        return;
                    }
                    if (args.length == 0) {
                        continue;
                    }
                    out.write(handle(args).getBytes(StandardCharsets.UTF_8));
                    out.flush();
                }
            } catch (IOException ignored) {
                // connection closed
            }
        }

        private String handle(String[] args) {
            String cmd = args[0].toUpperCase();
            switch (cmd) {
                case "PING":
                    return "+PONG\r\n";
                case "AUTH":
                case "CLIENT":
                case "SELECT":
                    return "+OK\r\n";
                case "SET":
                    if (args.length >= 3) {
                        data.put(args[1], args[2]);
                    }
                    return "+OK\r\n";
                case "GET": {
                    String v = args.length >= 2 ? data.get(args[1]) : null;
                    if (v == null) {
                        return "$-1\r\n";
                    }
                    byte[] bytes = v.getBytes(StandardCharsets.UTF_8);
                    return "$" + bytes.length + "\r\n" + v + "\r\n";
                }
                case "DEL": {
                    String removed = args.length >= 2 ? data.remove(args[1]) : null;
                    return ":" + (removed == null ? 0 : 1) + "\r\n";
                }
                default:
                    return "-ERR unknown\r\n";
            }
        }

        private static String[] readCommand(InputStream in) throws IOException {
            String header = readLine(in);
            if (header == null || !header.startsWith("*")) {
                return null;
            }
            int count = Integer.parseInt(header.substring(1));
            List<String> args = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                String lenLine = readLine(in);
                if (lenLine == null || !lenLine.startsWith("$")) {
                    return null;
                }
                int len = Integer.parseInt(lenLine.substring(1));
                byte[] buf = new byte[len];
                int read = 0;
                while (read < len) {
                    int n = in.read(buf, read, len - read);
                    if (n < 0) {
                        return null;
                    }
                    read += n;
                }
                in.read();
                in.read();
                args.add(new String(buf, StandardCharsets.UTF_8));
            }
            return args.toArray(new String[0]);
        }

        private static String readLine(InputStream in) throws IOException {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            int prev = -1;
            int cur;
            while ((cur = in.read()) != -1) {
                if (prev == '\r' && cur == '\n') {
                    byte[] bytes = buf.toByteArray();
                    return new String(bytes, 0, Math.max(0, bytes.length - 1), StandardCharsets.UTF_8);
                }
                buf.write(cur);
                prev = cur;
            }
            return null;
        }

        @Override
        public void close() throws IOException {
            serverSocket.close();
            thread.interrupt();
        }
    }

    @Test
    void sharedStoreRoundTripsAuthorityAndPriorCustomer() throws Exception {
        try (FakeRedis redis = new FakeRedis()) {
            SimulationSharedRedisClient client = new SimulationSharedRedisClient(
                    Map.of("SC_SIM_REDIS_HOST", "127.0.0.1", "SC_SIM_REDIS_PORT", Integer.toString(redis.port())));
            SimulationSharedAuthorityStore store = new SimulationSharedAuthorityStore(client);
            assertThat(store.isSharedEnabled()).isTrue();

            UUID userId = UUID.randomUUID();
            store.recordAuthority(userId, Authority.CUSTOMER_USER);
            assertThat(store.lookupAuthority(userId)).contains(Authority.CUSTOMER_USER);
            assertThat(store.lookupAuthority(UUID.randomUUID())).isEmpty();

            UUID customerId = UUID.randomUUID();
            store.recordPriorCustomer(userId, new CustomerId(customerId));
            assertThat(store.consumePriorCustomer(userId)).get()
                    .satisfies(cid -> assertThat(cid.getId()).isEqualTo(customerId));
            // consumed exactly once across nodes
            assertThat(store.consumePriorCustomer(userId)).isEmpty();
        }
    }

    @Test
    void disabledStoreNeverThrows() {
        SimulationSharedAuthorityStore store = new SimulationSharedAuthorityStore(
                new SimulationSharedRedisClient(Map.of()));
        UUID userId = UUID.randomUUID();
        assertThat(store.isSharedEnabled()).isFalse();
        store.recordAuthority(userId, Authority.CUSTOMER_USER);
        store.recordPriorCustomer(userId, new CustomerId(UUID.randomUUID()));
        assertThat(store.lookupAuthority(userId)).isEmpty();
        assertThat(store.consumePriorCustomer(userId)).isEmpty();
    }

    @Test
    void unreachableSimRedisDegradesSafely() {
        SimulationSharedRedisClient client = new SimulationSharedRedisClient(
                Map.of("SC_SIM_REDIS_HOST", "127.0.0.1", "SC_SIM_REDIS_PORT", "1"));
        SimulationSharedAuthorityStore store = new SimulationSharedAuthorityStore(client);
        UUID userId = UUID.randomUUID();
        store.recordAuthority(userId, Authority.CUSTOMER_USER);
        store.recordPriorCustomer(userId, new CustomerId(UUID.randomUUID()));
        assertThat(store.lookupAuthority(userId)).isEmpty();
        assertThat(store.consumePriorCustomer(userId)).isEmpty();
    }
}
