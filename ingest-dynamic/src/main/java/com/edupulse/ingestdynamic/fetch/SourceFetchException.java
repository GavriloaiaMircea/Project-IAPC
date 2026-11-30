package com.edupulse.ingestdynamic.fetch;

/**
 * A source could not be downloaded: network error, timeout, non-2xx status or a response that
 * is too large.
 */
public class SourceFetchException extends RuntimeException {

    public SourceFetchException(String message) {
        super(message);
    }

    public SourceFetchException(String message, Throwable cause) {
        super(message, cause);
    }
}
