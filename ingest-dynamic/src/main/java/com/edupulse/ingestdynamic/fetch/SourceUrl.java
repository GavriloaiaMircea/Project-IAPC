package com.edupulse.ingestdynamic.fetch;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;

/**
 * A validated, normalized source URL.
 * <p>
 * Only absolute {@code http} and {@code https} URLs with a host are accepted, and credentials in
 * the URL are refused so they never end up in logs or chunk metadata. Normalization makes the
 * same page always produce the same {@code doc_id}: scheme and host are lower-cased, the default
 * port and the fragment are dropped, an empty path becomes {@code /}, and {@code ./..} segments
 * are resolved. The query string is kept because it can select different content.
 * <p>
 * Full SSRF protection (allowlist, private address ranges) is a later task (S2T4).
 */
public record SourceUrl(URI uri) {

    static final int MAX_LENGTH = 2048;
    private static final Set<String> SCHEMES = Set.of("http", "https");

    public static SourceUrl parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidUrlException("URL is missing");
        }
        String trimmed = raw.strip();
        if (trimmed.length() > MAX_LENGTH) {
            throw new InvalidUrlException("URL is longer than " + MAX_LENGTH + " characters");
        }
        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException e) {
            throw new InvalidUrlException("Not a valid URL: " + e.getReason());
        }
        String scheme = uri.getScheme() == null ? null : uri.getScheme().toLowerCase(Locale.ROOT);
        if (scheme == null || !SCHEMES.contains(scheme)) {
            throw new InvalidUrlException("Only http and https URLs are supported: " + trimmed);
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new InvalidUrlException("URL has no valid host: " + trimmed);
        }
        if (uri.getRawUserInfo() != null) {
            throw new InvalidUrlException("URLs with credentials are not accepted");
        }

        StringBuilder normalized = new StringBuilder(scheme).append("://")
                .append(uri.getHost().toLowerCase(Locale.ROOT));
        int port = uri.getPort();
        if (port != -1 && !isDefaultPort(scheme, port)) {
            normalized.append(':').append(port);
        }
        String path = uri.getRawPath();
        normalized.append(path == null || path.isEmpty() ? "/" : path);
        if (uri.getRawQuery() != null) {
            normalized.append('?').append(uri.getRawQuery());
        }
        return new SourceUrl(URI.create(normalized.toString()).normalize());
    }

    /** The normalized URL, stored as {@code source_url}. */
    public String value() {
        return uri.toString();
    }

    /** Short readable name, stored as {@code source}: host and path, e.g. {@code github.com/pgvector/pgvector}. */
    public String displayName() {
        String path = uri.getPath();
        if (path == null || path.equals("/")) {
            return uri.getHost();
        }
        String trimmed = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        return uri.getHost() + trimmed;
    }

    private static boolean isDefaultPort(String scheme, int port) {
        return ("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443);
    }
}
