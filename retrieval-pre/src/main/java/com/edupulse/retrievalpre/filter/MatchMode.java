package com.edupulse.retrievalpre.filter;

import java.util.Arrays;
import java.util.Optional;

/**
 * How the conditions of a filter are combined: {@code all} (AND) or {@code any} (OR).
 */
public enum MatchMode {

    ALL("all", "AND"),
    ANY("any", "OR");

    private final String token;
    private final String connective;

    MatchMode(String token, String connective) {
        this.token = token;
        this.connective = connective;
    }

    public String token() {
        return token;
    }

    /** {@code AND} or {@code OR}, used to describe the filter in logs and responses. */
    public String connective() {
        return connective;
    }

    public static Optional<MatchMode> fromToken(String token) {
        return Arrays.stream(values()).filter(mode -> mode.token.equals(token)).findFirst();
    }
}
