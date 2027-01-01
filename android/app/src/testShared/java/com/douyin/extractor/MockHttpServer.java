package com.douyin.extractor;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal HTTP/1.1 server shared by the JVM unit tests and the on-device tests.
 *
 * It only uses java.base, so it compiles against android.jar too, and it records
 * every request so tests can assert on the exact API calls the app made.
 */
final class MockHttpServer implements Runnable {

    interface Handler {
        Response handle(Request request) throws IOException;
    }

    static final class Request {
        final String method;
        final String path;
        final String query;
        final Map<String, String> headers;
        final String body;

        Request(String method, String path, Map<String, String> headers, String body) {
            this(method, path, "", headers, body);
        }

        Request(String method, String path, String query, Map<String, String> headers,
                String body) {
            this.method = method;
            this.path = path;
            this.query = query == null ? "" : query;
            this.headers = headers;
            this.body = body;
        }

        String header(String name) {
            return headers.get(name.toLowerCase());
        }
    }

    static final class Response {
        final int status;
        final String contentType;
        final byte[] body;
        final Map<String, String> headers = new LinkedHashMap<>();

        Response(int status, String contentType, byte[] body) {
            this.status = status;
            this.contentType = contentType;
            this.body = body;
        }

        static Response of(int status, String contentType, String body) {
            return new Response(status, contentType, body.getBytes(StandardCharsets.UTF_8));
        }

        static Response ofBytes(int status, String contentType, byte[] body) {
            return new Response(status, contentType, body);
        }

        Response header(String name, String value) {
            headers.put(name, value);
            return this;
        }
    }

    private final ServerSocket serverSocket;
    private final Handler handler;
    private final Thread thread;
    private final List<Request> requests = Collections.synchronizedList(new ArrayList<>());
    private volatile boolean running = true;

    MockHttpServer(Handler handler) throws IOException {
        this(handler, InetAddress.getByName("127.0.0.1"));
    }

    MockHttpServer(Handler handler, InetAddress bind) throws IOException {
        this.handler = handler;
        this.serverSocket = new ServerSocket(0, 50, bind);
        this.thread = new Thread(this, "mock-http");
        this.thread.setDaemon(true);
        this.thread.start();
    }

    int port() {
        return serverSocket.getLocalPort();
    }

    /**
     * Loopback base URL. The instrumentation runs inside the app process on the
     * device, so on-device tests reach the server through loopback too — 10.0.2.2
     * would leave the device and hit the host machine instead.
     */
    String baseUrl() {
        return "http://127.0.0.1:" + port();
    }

    List<Request> requests() {
        synchronized (requests) {
            return new ArrayList<>(requests);
        }
    }

    int count(String method, String pathPrefix) {
        int count = 0;
        for (Request request : requests()) {
            if (request.method.equals(method) && request.path.startsWith(pathPrefix)) {
                count++;
            }
        }
        return count;
    }

    void close() {
        running = false;
        try {
            serverSocket.close();
        } catch (IOException ignored) {
            // already closed
        }
    }

    @Override
    public void run() {
        while (running) {
            final Socket client;
            try {
                client = serverSocket.accept();
            } catch (IOException e) {
                if (!running) {
                    return;
                }
                continue;
            }
            Thread worker = new Thread(() -> {
                try {
                    serve(client);
                } catch (IOException ignored) {
                    // client went away; nothing to assert
                } finally {
                    try {
                        client.close();
                    } catch (IOException ignored) {
                        // already closed
                    }
                }
            }, "mock-http-connection");
            worker.setDaemon(true);
            worker.start();
        }
    }

    private void serve(Socket client) throws IOException {
        InputStream input = client.getInputStream();
        String requestLine = readLine(input);
        if (requestLine == null || requestLine.isEmpty()) {
            return;
        }
        String[] parts = requestLine.split(" ");
        String method = parts.length > 0 ? parts[0] : "GET";
        String target = parts.length > 1 ? parts[1] : "/";

        Map<String, String> headers = new LinkedHashMap<>();
        String line;
        while ((line = readLine(input)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                headers.put(line.substring(0, colon).trim().toLowerCase(),
                        line.substring(colon + 1).trim());
            }
        }

        String body = "";
        String lengthHeader = headers.get("content-length");
        if (lengthHeader != null) {
            int length = Integer.parseInt(lengthHeader.trim());
            body = new String(readBytes(input, length), StandardCharsets.UTF_8);
        }

        int query = target.indexOf('?');
        String path = query >= 0 ? target.substring(0, query) : target;
        String queryString = query >= 0 ? target.substring(query + 1) : "";

        Request request = new Request(method, path, queryString, headers, body);
        requests.add(request);

        Response response;
        try {
            response = handler.handle(request);
        } catch (RuntimeException e) {
            response = Response.of(500, "text/plain", e.toString());
        }
        write(client.getOutputStream(), response);
    }

    private void write(OutputStream output, Response response) throws IOException {
        StringBuilder head = new StringBuilder();
        head.append("HTTP/1.1 ").append(response.status).append(" OK\r\n");
        if (response.contentType != null) {
            head.append("Content-Type: ").append(response.contentType).append("\r\n");
        }
        head.append("Content-Length: ").append(response.body.length).append("\r\n");
        for (Map.Entry<String, String> entry : response.headers.entrySet()) {
            head.append(entry.getKey()).append(": ").append(entry.getValue()).append("\r\n");
        }
        head.append("Connection: close\r\n\r\n");
        output.write(head.toString().getBytes(StandardCharsets.UTF_8));
        output.write(response.body);
        output.flush();
    }

    private static String readLine(InputStream input) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int read;
        while ((read = input.read()) != -1) {
            if (read == '\n') {
                break;
            }
            if (read != '\r') {
                line.write(read);
            }
        }
        if (read == -1 && line.size() == 0) {
            return null;
        }
        return new String(line.toByteArray(), StandardCharsets.UTF_8);
    }

    private static byte[] readBytes(InputStream input, int length) throws IOException {
        byte[] buffer = new byte[length];
        int offset = 0;
        while (offset < length) {
            int read = input.read(buffer, offset, length - offset);
            if (read == -1) {
                break;
            }
            offset += read;
        }
        if (offset == length) {
            return buffer;
        }
        byte[] partial = new byte[offset];
        System.arraycopy(buffer, 0, partial, 0, offset);
        return partial;
    }
}
