package com.edupulse.retrievalpost.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

/**
 * A tiny HTTP server on 127.0.0.1 with a random port, standing in for retrieval-pre and the
 * reranker, so tests need neither Docker nor internet access. Every request is recorded; unknown
 * paths return 404.
 */
public final class FakeHttpServer implements AutoCloseable {

    private final HttpServer server;
    private final Map<String, Response> responses = new ConcurrentHashMap<>();
    private final List<Request> requests = new CopyOnWriteArrayList<>();

    public FakeHttpServer() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", this::handle);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    public FakeHttpServer json(String path, int status, String body) {
        return respond(path, status, "application/json", body, Duration.ZERO);
    }

    public FakeHttpServer respond(String path, int status, String contentType, String body, Duration delay) {
        responses.put(path, new Response(status, contentType, body.getBytes(StandardCharsets.UTF_8), delay));
        return this;
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public List<Request> requests() {
        return requests;
    }

    /** A base URL where nothing listens (connection refused). */
    public static String closedPortUrl() {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return "http://127.0.0.1:" + socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI(), body));
        Response response = responses.getOrDefault(exchange.getRequestURI().getPath(),
                new Response(404, "text/plain", "not found".getBytes(StandardCharsets.UTF_8), Duration.ZERO));
        try {
            Thread.sleep(response.delay().toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        exchange.getResponseHeaders().set("Content-Type", response.contentType());
        exchange.sendResponseHeaders(response.status(), response.body().length == 0 ? -1 : response.body().length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(response.body());
        } catch (IOException ignored) {
            // the client may have given up already (timeout tests)
        }
    }

    /**
     * @param uri  request URI as received (raw query still percent-encoded)
     * @param body request body
     */
    public record Request(String method, URI uri, String body) {
    }

    private record Response(int status, String contentType, byte[] body, Duration delay) {
    }
}
