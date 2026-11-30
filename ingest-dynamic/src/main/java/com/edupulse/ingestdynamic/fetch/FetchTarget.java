package com.edupulse.ingestdynamic.fetch;

import com.edupulse.ingestdynamic.extract.ContentFormat;

import java.net.URI;
import java.util.Map;

/**
 * What to download for a source URL. Usually the URL itself; for a repository it is the API
 * address of its README.
 *
 * @param uri            address to download
 * @param headers        extra request headers
 * @param expectedFormat format known in advance, or null to detect it from the response
 */
public record FetchTarget(URI uri, Map<String, String> headers, ContentFormat expectedFormat) {

    public static FetchTarget direct(SourceUrl url) {
        return new FetchTarget(url.uri(), Map.of(), null);
    }
}
