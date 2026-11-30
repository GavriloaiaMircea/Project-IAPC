package com.edupulse.ingestdynamic.fetch;

/**
 * The given source is not an acceptable URL (wrong scheme, no host, credentials in the URL...).
 */
public class InvalidUrlException extends RuntimeException {

    public InvalidUrlException(String message) {
        super(message);
    }
}
