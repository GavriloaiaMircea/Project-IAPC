package com.edupulse.retrievalpre.filter;

import java.util.Arrays;
import java.util.Optional;

/**
 * Comparison operators accepted in a filter. Which ones a field allows depends on its {@link FieldType}.
 */
public enum FilterOperator {

    EQ("eq"),
    NE("ne"),
    IN("in"),
    GT("gt"),
    GTE("gte"),
    LT("lt"),
    LTE("lte");

    private final String token;

    FilterOperator(String token) {
        this.token = token;
    }

    /** Name used in the URL, e.g. {@code gte}. */
    public String token() {
        return token;
    }

    /** Exact, case-sensitive lookup of a URL token. */
    public static Optional<FilterOperator> fromToken(String token) {
        return Arrays.stream(values()).filter(op -> op.token.equals(token)).findFirst();
    }
}
