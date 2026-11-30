package com.edupulse.retrievalpost.support;

import java.net.ConnectException;

/**
 * Makes request text safe for a log line or an error message: control characters (e.g. CR/LF,
 * which could forge log lines) are replaced and long values are shortened.
 */
public final class LogText {

    private static final int MAX_LENGTH = 200;

    private LogText() {
    }

    public static String of(Object value) {
        String text = String.valueOf(value).replaceAll("\\p{Cntrl}", "?");
        return text.length() > MAX_LENGTH ? text.substring(0, MAX_LENGTH) + "..." : text;
    }

    /**
     * Short reason of a failure for logs and responses: the class of the deepest cause and its
     * message, e.g. {@code HttpTimeoutException: request timed out}; a refused connection is
     * reported as {@code connection refused}.
     */
    public static String reason(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) {
            if (root instanceof ConnectException) {
                // the JDK client hides the refusal behind a ClosedChannelException
                return "connection refused";
            }
            root = root.getCause();
        }
        if (root instanceof ConnectException) {
            return "connection refused";
        }
        String message = root.getMessage();
        String name = root.getClass().getSimpleName();
        return message == null || message.isBlank() ? name : name + ": " + of(message);
    }
}
