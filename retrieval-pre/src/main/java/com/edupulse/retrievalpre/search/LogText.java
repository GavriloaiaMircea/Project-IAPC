package com.edupulse.retrievalpre.search;

/**
 * Makes request text safe for a log line: control characters (e.g. CR/LF, which could forge log
 * lines) are replaced and long values are shortened.
 */
public final class LogText {

    private static final int MAX_LENGTH = 200;

    private LogText() {
    }

    public static String of(Object value) {
        String text = String.valueOf(value).replaceAll("\\p{Cntrl}", "?");
        return text.length() > MAX_LENGTH ? text.substring(0, MAX_LENGTH) + "..." : text;
    }
}
