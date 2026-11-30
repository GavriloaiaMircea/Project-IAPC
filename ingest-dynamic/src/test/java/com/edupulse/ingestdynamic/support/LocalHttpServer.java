package com.edupulse.ingestdynamic.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

/**
 * A tiny HTTP server on 127.0.0.1 with a random port, so tests never need internet access.
 * Unknown paths return 404.
 */
public final class LocalHttpServer implements AutoCloseable {

    private final HttpServer server;
    private final Map<String, Response> responses = new ConcurrentHashMap<>();
    private final List<Map<String, List<String>>> requestHeaders = new CopyOnWriteArrayList<>();

    public LocalHttpServer() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", this::handle);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    public LocalHttpServer serve(String path, String contentType, byte[] body) {
        return serve(path, 200, contentType, body, Map.of(), Duration.ZERO);
    }

    public LocalHttpServer serve(String path, String contentType, String body) {
        return serve(path, contentType, body.getBytes(StandardCharsets.UTF_8));
    }

    public LocalHttpServer serveStatus(String path, int status) {
        return serve(path, status, "text/plain", ("status " + status).getBytes(StandardCharsets.UTF_8), Map.of(),
                Duration.ZERO);
    }

    public LocalHttpServer redirect(String path, String target) {
        return serve(path, 302, "text/plain", new byte[0], Map.of("Location", url(target)), Duration.ZERO);
    }

    public LocalHttpServer serveSlowly(String path, Duration delay) {
        return serve(path, 200, "text/html", "<p>late</p>".getBytes(StandardCharsets.UTF_8), Map.of(), delay);
    }

    public LocalHttpServer serve(String path, int status, String contentType, byte[] body,
                                 Map<String, String> headers, Duration delay) {
        responses.put(path, new Response(status, contentType, body, headers, delay));
        return this;
    }

    public String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    public URI uri(String path) {
        return URI.create(url(path));
    }

    /** Headers of every request received, in order. */
    public List<Map<String, List<String>>> requestHeaders() {
        return requestHeaders;
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        requestHeaders.add(Map.copyOf(exchange.getRequestHeaders()));
        Response response = responses.get(exchange.getRequestURI().getPath());
        if (response == null) {
            response = new Response(404, "text/plain", "not found".getBytes(StandardCharsets.UTF_8), Map.of(),
                    Duration.ZERO);
        }
        try {
            Thread.sleep(response.delay().toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        exchange.getResponseHeaders().set("Content-Type", response.contentType());
        response.headers().forEach((name, value) -> exchange.getResponseHeaders().set(name, value));
        exchange.sendResponseHeaders(response.status(), response.body().length == 0 ? -1 : response.body().length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(response.body());
        } catch (IOException ignored) {
            // the client may hang up early (e.g. size limit tests)
        }
    }

    private record Response(int status, String contentType, byte[] body, Map<String, String> headers,
                            Duration delay) {
    }
}
