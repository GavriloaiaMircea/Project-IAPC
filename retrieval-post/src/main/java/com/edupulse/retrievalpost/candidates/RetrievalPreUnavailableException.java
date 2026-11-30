package com.edupulse.retrievalpost.candidates;

/**
 * retrieval-pre could not be reached, timed out, failed (5xx) or answered with something that is
 * not a search result. Without candidates there is nothing to rerank, so the request fails (503).
 */
public class RetrievalPreUnavailableException extends RuntimeException {

    public RetrievalPreUnavailableException(String message) {
        super(message);
    }

    public RetrievalPreUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
