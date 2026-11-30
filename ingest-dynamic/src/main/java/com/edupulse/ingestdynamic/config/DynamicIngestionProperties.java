package com.edupulse.ingestdynamic.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import java.time.Duration;

/**
 * Settings for internet ingestion, bound from {@code app.ingest.*} in application.yaml.
 *
 * @param chunkSize      maximum chunk length in characters
 * @param chunkOverlap   characters repeated from the end of the previous chunk
 * @param connectTimeout time allowed to open the connection to a source
 * @param fetchTimeout   time allowed for the whole download (headers and body)
 * @param maxContentSize larger responses are rejected
 * @param userAgent      User-Agent header sent with every request
 * @param githubApiUrl   GitHub REST API used to read a repository's README
 */
@ConfigurationProperties("app.ingest")
public record DynamicIngestionProperties(int chunkSize, int chunkOverlap, Duration connectTimeout,
                                         Duration fetchTimeout, DataSize maxContentSize, String userAgent,
                                         String githubApiUrl) {
}
