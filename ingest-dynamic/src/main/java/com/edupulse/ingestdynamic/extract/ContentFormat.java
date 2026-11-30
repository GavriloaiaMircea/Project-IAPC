package com.edupulse.ingestdynamic.extract;

import com.edupulse.ingestcommon.document.InvalidDocumentException;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Kind of content a source returned, decided from the Content-Type header, the URL extension
 * and, when those are missing or generic, the first bytes of the body.
 */
public enum ContentFormat {
    HTML,
    PDF,
    MARKDOWN,
    TEXT;

    private static final int SNIFF_BYTES = 1024;

    public static ContentFormat detect(String contentType, URI uri, byte[] body) {
        String mime = mimeType(contentType);
        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
        String head = head(body);

        if (mime.equals("application/pdf") || head.startsWith("%PDF-")) {
            return PDF;
        }
        switch (mime) {
            case "text/html", "application/xhtml+xml" -> {
                return HTML;
            }
            case "text/markdown", "text/x-markdown" -> {
                return MARKDOWN;
            }
            case "text/plain" -> {
                return isMarkdownPath(path) ? MARKDOWN : TEXT;
            }
            case "", "application/octet-stream", "binary/octet-stream" -> {
                if (path.endsWith(".pdf")) {
                    return PDF;
                }
                if (isMarkdownPath(path)) {
                    return MARKDOWN;
                }
                if (path.endsWith(".txt")) {
                    return TEXT;
                }
                String lower = head.stripLeading().toLowerCase(Locale.ROOT);
                if (path.endsWith(".html") || path.endsWith(".htm")
                        || lower.startsWith("<!doctype html") || lower.contains("<html")) {
                    return HTML;
                }
            }
            default -> {
                // fall through to the error below
            }
        }
        throw new InvalidDocumentException("Unsupported content type '" + contentType + "' at " + uri);
    }

    /** {@code text/html; charset=UTF-8 -> text/html}; empty when the header is missing. */
    static String mimeType(String contentType) {
        if (contentType == null) {
            return "";
        }
        int semicolon = contentType.indexOf(';');
        String mime = semicolon >= 0 ? contentType.substring(0, semicolon) : contentType;
        return mime.strip().toLowerCase(Locale.ROOT);
    }

    private static boolean isMarkdownPath(String path) {
        return path.endsWith(".md") || path.endsWith(".markdown");
    }

    private static String head(byte[] body) {
        if (body == null || body.length == 0) {
            return "";
        }
        return new String(body, 0, Math.min(body.length, SNIFF_BYTES), StandardCharsets.ISO_8859_1);
    }
}
