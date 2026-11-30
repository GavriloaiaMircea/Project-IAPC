package com.edupulse.retrievalpost.rerank;

/**
 * The reranker did not give usable scores: it is down, timed out, failed or returned something
 * invalid. The message is a short reason, returned to the client as {@code rerankError}.
 */
public class RerankerException extends RuntimeException {

    public RerankerException(String message) {
        super(message);
    }

    public RerankerException(String message, Throwable cause) {
        super(message, cause);
    }
}
