package com.edupulse.ingestdynamic.fetch;

import java.net.URI;
import java.time.Instant;

/**
 * A downloaded response body.
 *
 * @param finalUri    URI that answered, after redirects
 * @param contentType value of the Content-Type header, or null when missing
 * @param body        response body
 * @param fetchedAt   when the download finished
 */
public record FetchedContent(URI finalUri, String contentType, byte[] body, Instant fetchedAt) {
}
