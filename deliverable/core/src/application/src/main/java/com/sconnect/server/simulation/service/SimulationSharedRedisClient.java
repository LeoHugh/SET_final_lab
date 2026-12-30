// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Minimal dedicated Redis client for Sprint 4 cross-core simulation shared state.
 *
 * <p>Connects only to the simulation-specific Redis addressed by {@code SC_SIM_REDIS_HOST} /
 * {@code SC_SIM_REDIS_PORT} (optional {@code SC_SIM_REDIS_PASSWORD}); it never touches or reconfigures
 * the shared Spring Redis beans of the host application. Short connect/read timeouts keep revocation
 * checks fast; callers fail closed when shared state is unavailable.</p>
 */
public class SimulationSharedRedisClient {

    public static final String ENV_REDIS_HOST = "SC_SIM_REDIS_HOST";
    public static final String ENV_REDIS_PORT = "SC_SIM_REDIS_PORT";
    public static final String ENV_REDIS_PASSWORD = "SC_SIM_REDIS_PASSWORD";
    public static final int DEFAULT_REDIS_PORT = 6379;
    private static final int TIMEOUT_MS = 400;
    private static final Logger log = LoggerFactory.getLogger(SimulationSharedRedisClient.class);

    private final String host;
    private final int port;
    private final String password;

    public SimulationSharedRedisClient() {
        this(System.getenv());
    }

    public SimulationSharedRedisClient(Map<String, String> env) {
        String h = env == null ? null : env.get(ENV_REDIS_HOST);
        this.host = h == null ? "" : h.trim();
        int p = DEFAULT_REDIS_PORT;
        String rawPort = env == null ? null : env.get(ENV_REDIS_PORT);
        if (rawPort != null && !rawPort.isBlank()) {
            try {
                int parsed = Integer.parseInt(rawPort.trim());
                if (parsed > 0 && parsed <= 65535) {
                    p = parsed;
                }
            } catch (NumberFormatException ignored) {
                log.warn("Ignoring invalid {} value; using {}", ENV_REDIS_PORT, DEFAULT_REDIS_PORT);
            }
        }
        this.port = p;
        String pw = env == null ? null : env.get(ENV_REDIS_PASSWORD);
        this.password = pw == null ? "" : pw;
    }

    public boolean isEnabled() {
        return !host.isEmpty();
    }

    public String get(String key) {
        if (!isEnabled() || key == null) {
            return null;
        }
        Object reply = withConnection(conn -> {
            command(conn, "GET", key);
            return readReply(conn.in);
        });
        return reply instanceof String s ? s : null;
    }

    public void set(String key, String value, int ttlSeconds) {
        if (!isEnabled() || key == null || value == null) {
            return;
        }
        withConnection(conn -> {
            if (ttlSeconds > 0) {
                command(conn, "SET", key, value, "EX", Integer.toString(ttlSeconds));
            } else {
                command(conn, "SET", key, value);
            }
            readReply(conn.in);
            return null;
        });
    }

    public void del(String key) {
        if (!isEnabled() || key == null) {
            return;
        }
        withConnection(conn -> {
            command(conn, "DEL", key);
            readReply(conn.in);
            return null;
        });
    }

    private interface RedisOperation<T> {
        T apply(Connection conn) throws IOException;
    }

    private static final class Connection {
        final Socket socket;
        final BufferedInputStream in;
        final BufferedOutputStream out;

        Connection(Socket socket) throws IOException {
            this.socket = socket;
            this.in = new BufferedInputStream(socket.getInputStream());
            this.out = new BufferedOutputStream(socket.getOutputStream());
        }
    }

    private <T> T withConnection(RedisOperation<T> op) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), TIMEOUT_MS);
            socket.setSoTimeout(TIMEOUT_MS);
            Connection conn = new Connection(socket);
            if (!password.isEmpty()) {
                command(conn, "AUTH", password);
                readReply(conn.in);
            }
            return op.apply(conn);
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("sim-redis unavailable: " + e.getMessage(), e);
        }
    }

    private static void command(Connection conn, String... args) throws IOException {
        OutputStream out = conn.out;
        out.write(("*" + args.length + "\r\n").getBytes(StandardCharsets.UTF_8));
        for (String arg : args) {
            byte[] bytes = arg.getBytes(StandardCharsets.UTF_8);
            out.write(("$" + bytes.length + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(bytes);
            out.write("\r\n".getBytes(StandardCharsets.UTF_8));
        }
        out.flush();
    }

    private static Object readReply(InputStream in) throws IOException {
        int prefix = in.read();
        if (prefix == -1) {
            throw new IOException("unexpected EOF from sim-redis");
        }
        String line = readLine(in);
        switch (prefix) {
            case '+':
                return line;
            case '-':
                throw new IOException("sim-redis error: " + line);
            case ':':
                return Long.parseLong(line.trim());
            case '$': {
                int len = Integer.parseInt(line.trim());
                if (len < 0) {
                    return null;
                }
                byte[] buf = new byte[len];
                int read = 0;
                while (read < len) {
                    int n = in.read(buf, read, len - read);
                    if (n < 0) {
                        throw new IOException("truncated bulk reply from sim-redis");
                    }
                    read += n;
                }
                in.read();
                in.read();
                return new String(buf, StandardCharsets.UTF_8);
            }
            case '*': {
                int count = Integer.parseInt(line.trim());
                if (count < 0) {
                    return null;
                }
                java.util.List<Object> list = new java.util.ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    list.add(readReply(in));
                }
                return list;
            }
            default:
                throw new IOException("unexpected RESP prefix: " + (char) prefix);
        }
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
        throw new IOException("unterminated line from sim-redis");
    }
}
