package com.edupulse.retrievalpost.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Settings for reranked search, bound from {@code app.rerank.*} in application.yaml.
 *
 * @param retrievalPreUrl   base URL of retrieval-pre, which returns the top-N candidates
 * @param rerankerUrl       base URL of the reranker (text-embeddings-inference, {@code POST /rerank})
 * @param model             reranker model the container serves (shown in responses and logs)
 * @param defaultTopK       chunks returned when {@code k} is not given
 * @param defaultCandidates candidates (N) taken from retrieval-pre when {@code n} is not given
 * @param maxCandidates     largest accepted {@code n}; must not exceed retrieval-pre's max-top-k
 * @param connectTimeout    time allowed to open a connection to either service
 * @param retrievalTimeout  time allowed for a retrieval-pre response (it embeds the query)
 * @param rerankerTimeout   time allowed for a reranker response; after it the original order is kept
 */
@ConfigurationProperties("app.rerank")
public record RerankProperties(String retrievalPreUrl, String rerankerUrl, String model, int defaultTopK,
                               int defaultCandidates, int maxCandidates, Duration connectTimeout,
                               Duration retrievalTimeout, Duration rerankerTimeout) {

    public RerankProperties {
        if (retrievalPreUrl == null || retrievalPreUrl.isBlank() || rerankerUrl == null || rerankerUrl.isBlank()) {
            throw new IllegalArgumentException("app.rerank: retrieval-pre-url and reranker-url are required");
        }
        if (maxCandidates < 1 || defaultCandidates < 1 || defaultCandidates > maxCandidates) {
            throw new IllegalArgumentException("app.rerank: need 1 <= default-candidates <= max-candidates");
        }
        if (defaultTopK < 1 || defaultTopK > defaultCandidates) {
            throw new IllegalArgumentException("app.rerank: need 1 <= default-top-k <= default-candidates");
        }
        if (isNotPositive(connectTimeout) || isNotPositive(retrievalTimeout) || isNotPositive(rerankerTimeout)) {
            throw new IllegalArgumentException("app.rerank: timeouts must be positive");
        }
        retrievalPreUrl = stripTrailingSlash(retrievalPreUrl);
        rerankerUrl = stripTrailingSlash(rerankerUrl);
    }

    private static boolean isNotPositive(Duration duration) {
        return duration == null || duration.isZero() || duration.isNegative();
    }

    private static String stripTrailingSlash(String url) {
        String trimmed = url.strip();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }
}
