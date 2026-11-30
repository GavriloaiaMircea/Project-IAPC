package com.edupulse.retrievalpost.support;

import com.edupulse.retrievalpost.config.RerankProperties;

import java.time.Duration;

/** Settings for tests: defaults k=5, n=20, max 20, short timeouts. */
public final class TestProperties {

    public static final String MODEL = "BAAI/bge-reranker-base";

    private TestProperties() {
    }

    public static RerankProperties rerank(String retrievalPreUrl, String rerankerUrl) {
        return rerank(retrievalPreUrl, rerankerUrl, Duration.ofSeconds(2));
    }

    public static RerankProperties rerank(String retrievalPreUrl, String rerankerUrl, Duration rerankerTimeout) {
        return new RerankProperties(retrievalPreUrl, rerankerUrl, MODEL, 5, 20, 20, Duration.ofSeconds(1),
                Duration.ofSeconds(2), rerankerTimeout);
    }
}
