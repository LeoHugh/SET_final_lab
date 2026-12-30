package com.sconnect.simulation.service;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Minimal persistent-connection RESP2 test double (binary safe) for unit tests of
 * {@link SimulationRedisClient}/{@link SharedStorageService}. Never used in production.
 */
final class FakeRedisServer implements AutoCloseable {
    private final ServerSocket serverSocket;
    private final Thread acceptThread;
    private final Map<String, byte[]> data = new ConcurrentHashMap<>();

    FakeRedisServer() throws IOException {
        this.serverSocket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        this.acceptThread = new Thread(this::acceptLoop, "fake-redis-accept");
        this.acceptThread.setDaemon(true);
        this.acceptThread.start();
    }

    int port() {
        return serverSocket.getLocalPort();
    }

    byte[] raw(String key) {
        return data.get(key);
    }

    private void acceptLoop() {
        while (!serverSocket.isClosed()) {
            try {
                Socket socket = serverSocket.accept();
                Thread handler = new Thread(() -> serve(socket), "fake-redis-conn");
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
                List<byte[]> args = readCommand(in);
                if (args == null) {
                    return;
                }
                if (args.isEmpty()) {
                    continue;
                }
                out.write(handle(args));
                out.flush();
            }
        } catch (IOException ignored) {
            // connection closed
        }
    }

    private byte[] handle(List<byte[]> args) {
        String cmd = new String(args.get(0), StandardCharsets.UTF_8).toUpperCase(Locale.ROOT);
        switch (cmd) {
            case "PING":
                return simple("+PONG\r\n");
            case "AUTH":
            case "CLIENT":
            case "SELECT":
                return simple("+OK\r\n");
            case "SET": {
                if (args.size() < 3) {
                    return simple("-ERR wrong number of arguments\r\n");
                }
                String key = new String(args.get(1), StandardCharsets.UTF_8);
                byte[] value = args.get(2);
                boolean nx = false;
                boolean xx = false;
                for (int i = 3; i < args.size(); i++) {
                    String opt = new String(args.get(i), StandardCharsets.UTF_8).toUpperCase(Locale.ROOT);
                    if ("NX".equals(opt)) {
                        nx = true;
                    } else if ("XX".equals(opt)) {
                        xx = true;
                    }
                }
                if (nx && data.containsKey(key)) {
                    return simple("$-1\r\n");
                }
                if (xx && !data.containsKey(key)) {
                    return simple("$-1\r\n");
                }
                data.put(key, value.clone());
                return simple("+OK\r\n");
            }
            case "GET": {
                byte[] value = data.get(new String(args.get(1), StandardCharsets.UTF_8));
                if (value == null) {
                    return simple("$-1\r\n");
                }
                return bulk(value);
            }
            case "DEL": {
                int removed = 0;
                for (int i = 1; i < args.size(); i++) {
                    if (data.remove(new String(args.get(i), StandardCharsets.UTF_8)) != null) {
                        removed++;
                    }
                }
                return simple(":" + removed + "\r\n");
            }
            case "EXISTS": {
                byte[] found = data.get(new String(args.get(1), StandardCharsets.UTF_8));
                return simple(":" + (found == null ? 0 : 1) + "\r\n");
            }
            case "INCR": {
                String key = new String(args.get(1), StandardCharsets.UTF_8);
                byte[] existing = data.get(key);
                long value = existing == null ? 0 : Long.parseLong(new String(existing, StandardCharsets.UTF_8));
                value++;
                data.put(key, Long.toString(value).getBytes(StandardCharsets.UTF_8));
                return simple(":" + value + "\r\n");
            }
            case "EXPIRE": {
                byte[] found = data.get(new String(args.get(1), StandardCharsets.UTF_8));
                return simple(":" + (found == null ? 0 : 1) + "\r\n");
            }
            case "EVAL":
                return simple(":1\r\n");
            default:
                return simple("-ERR unknown command\r\n");
        }
    }

    private static byte[] simple(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] bulk(byte[] value) {
        byte[] header = ("$" + value.length + "\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] result = new byte[header.length + value.length + 2];
        System.arraycopy(header, 0, result, 0, header.length);
        System.arraycopy(value, 0, result, header.length, value.length);
        result[header.length + value.length] = '\r';
        result[header.length + value.length + 1] = '\n';
        return result;
    }

    private static List<byte[]> readCommand(InputStream in) throws IOException {
        String header = readLine(in);
        if (header == null) {
            return null;
        }
        if (!header.startsWith("*")) {
            return List.of();
        }
        int count = Integer.parseInt(header.substring(1));
        List<byte[]> args = new ArrayList<>(count);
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
            int cr = in.read();
            int lf = in.read();
            if (cr != '\r' || lf != '\n') {
                return null;
            }
            args.add(buf);
        }
        return args;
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
    }
}
