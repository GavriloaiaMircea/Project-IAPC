package com.edupulse.ingestdynamic.fetch;

import com.edupulse.ingestdynamic.config.DynamicIngestionProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Downloads a source over HTTP(S).
 * <p>
 * Redirects are followed (but never from https to http), the connection and the whole download
 * have time limits, and bodies larger than the configured maximum are rejected while streaming.
 * Any failure becomes a {@link SourceFetchException} with a short, loggable reason.
 */
public class WebFetcher {

    private static final Logger log = LoggerFactory.getLogger(WebFetcher.class);

    private final HttpClient client;
    private final Duration fetchTimeout;
    private final long maxBytes;
    private final String userAgent;
    private final Clock clock;

    public WebFetcher(DynamicIngestionProperties properties, Clock clock) {
        this.client = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.fetchTimeout = properties.fetchTimeout();
        this.maxBytes = properties.maxContentSize().toBytes();
        this.userAgent = properties.userAgent();
        this.clock = clock;
    }

    /**
     * @param uri     absolute http(s) URI
     * @param headers extra request headers (e.g. Accept); may be empty
     */
    public FetchedContent fetch(URI uri, Map<String, String> headers) {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                .timeout(fetchTimeout)
                .header("User-Agent", userAgent)
                .GET();
        headers.forEach(request::header);

        long start = System.nanoTime();
        CompletableFuture<HttpResponse<byte[]>> future = client.sendAsync(request.build(), this::bodySubscriber);
        HttpResponse<byte[]> response;
        try {
            response = future.get(fetchTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new SourceFetchException("Timed out after " + fetchTimeout.toSeconds() + " s fetching " + uri);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            throw new SourceFetchException("Interrupted while fetching " + uri, e);
        } catch (ExecutionException e) {
            throw translate(uri, e.getCause());
        }

        int status = response.statusCode();
        if (status < 200 || status >= 300) {
            throw new SourceFetchException("HTTP " + status + " from " + uri);
        }
        String contentType = response.headers().firstValue("Content-Type").orElse(null);
        log.debug("Fetched {} ({}, {} bytes) in {} ms", response.uri(), contentType, response.body().length,
                (System.nanoTime() - start) / 1_000_000);
        return new FetchedContent(response.uri(), contentType, response.body(),
                clock.instant().truncatedTo(ChronoUnit.SECONDS));
    }

    private HttpResponse.BodySubscriber<byte[]> bodySubscriber(HttpResponse.ResponseInfo info) {
        if (info.statusCode() < 200 || info.statusCode() >= 300) {
            return HttpResponse.BodySubscribers.replacing(new byte[0]);
        }
        long declaredLength = info.headers().firstValueAsLong("Content-Length").orElse(-1);
        return new LimitedBodySubscriber(maxBytes, declaredLength);
    }

    private SourceFetchException translate(URI uri, Throwable cause) {
        for (Throwable t = cause; t != null; t = t.getCause()) {
            if (t instanceof LimitedBodySubscriber.ContentTooLargeException) {
                return new SourceFetchException(t.getMessage() + ": " + uri, t);
            }
            if (t instanceof HttpConnectTimeoutException) {
                return new SourceFetchException("Connection timed out: " + uri, t);
            }
            if (t instanceof HttpTimeoutException) {
                return new SourceFetchException("Timed out after " + fetchTimeout.toSeconds() + " s fetching " + uri, t);
            }
            if (t instanceof ConnectException) {
                return new SourceFetchException("Could not connect to " + uri.getHost() + " (" + rootCause(t) + ")", t);
            }
        }
        return new SourceFetchException("Download failed for " + uri + " (" + rootCause(cause) + ")", cause);
    }

    private static String rootCause(Throwable throwable) {
        Throwable root = throwable;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getMessage() == null
                ? root.getClass().getSimpleName()
                : root.getClass().getSimpleName() + ": " + root.getMessage();
    }
}
