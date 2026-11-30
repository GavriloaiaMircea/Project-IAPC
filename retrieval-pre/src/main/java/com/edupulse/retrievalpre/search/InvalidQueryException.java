package com.edupulse.retrievalpre.search;

/**
 * The search text was rejected before any embedding or database call; mapped to 400.
 */
public class InvalidQueryException extends RuntimeException {

    private final String query;

    /**
     * @param reason message for the client
     * @param query  the rejected text, for the log only (may be {@code null})
     */
    public InvalidQueryException(String reason, String query) {
        super(reason);
        this.query = query;
    }

    public String getQuery() {
        return query;
    }
}
