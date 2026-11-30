package com.edupulse.retrievalpost.rerank;

import com.edupulse.retrievalpost.config.HttpClients;
import com.edupulse.retrievalpost.config.RerankProperties;
import com.edupulse.retrievalpost.support.LogText;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.Arrays;
import java.util.List;

/**
 * Cross-encoder client for Hugging Face text-embeddings-inference:
 * {@code POST {reranker-url}/rerank} with {@code {"query": .., "texts": [..], "raw_scores": false}}.
 * TEI answers {@code [{"index": 3, "score": 0.98}, ...]}; with {@code raw_scores: false} the scores
 * are sigmoid-normalized (0 to 1).
 * <p>
 * Every failure becomes a {@link RerankerException} with a short reason: connection refused,
 * timeout (configurable), an HTTP error, or a response that does not give exactly one finite score
 * per text.
 */
@Component
public class RerankerClient {

    private final RestClient restClient;
    private final String baseUrl;
    private final RerankProperties properties;

    public RerankerClient(RestClient.Builder builder, RerankProperties properties) {
        this.restClient = HttpClients.restClient(builder, properties.rerankerUrl(), properties.connectTimeout(),
                properties.rerankerTimeout());
        this.baseUrl = properties.rerankerUrl();
        this.properties = properties;
    }

    /**
     * @param query the query, as searched by retrieval-pre
     * @param texts candidate chunks (not empty)
     * @return one relevance score per text, indexed like {@code texts}
     * @throws RerankerException when no valid score list could be obtained
     */
    public double[] rerank(String query, List<String> texts) {
        RankedText[] ranked;
        try {
            ranked = restClient.post()
                    .uri("/rerank")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(new RerankRequest(query, texts, false, true))
                    .retrieve()
                    .body(RankedText[].class);
        } catch (ResourceAccessException e) {
            if (isTimeout(e)) {
                throw new RerankerException("reranker timed out after " + properties.rerankerTimeout().toMillis()
                        + " ms", e);
            }
            throw new RerankerException("reranker is not reachable at " + baseUrl + " (" + LogText.reason(e) + ")", e);
        } catch (RestClientResponseException e) {
            throw new RerankerException("reranker answered HTTP " + e.getStatusCode().value() + ": "
                    + LogText.of(e.getResponseBodyAsString()), e);
        } catch (RestClientException e) {
            throw new RerankerException("reranker returned an invalid response (" + LogText.reason(e) + ")", e);
        }
        return scores(ranked, texts.size());
    }

    /** Model id, revision and TEI version reported by the container ({@code GET /info}), for the evaluation report. */
    public RerankerInfo info() {
        try {
            return restClient.get().uri("/info").accept(MediaType.APPLICATION_JSON).retrieve().body(RerankerInfo.class);
        } catch (RestClientException e) {
            throw new RerankerException("reranker info unavailable (" + LogText.reason(e) + ")", e);
        }
    }

    /** Checks the response and turns it into an array indexed like the texts. */
    static double[] scores(RankedText[] ranked, int expected) {
        if (ranked == null) {
            throw new RerankerException("reranker returned an empty response");
        }
        if (ranked.length != expected) {
            throw new RerankerException("reranker returned " + ranked.length + " scores for " + expected + " texts");
        }
        double[] scores = new double[expected];
        Arrays.fill(scores, Double.NaN);
        for (RankedText item : ranked) {
            if (item == null || item.index() == null || item.score() == null) {
                throw new RerankerException("reranker returned an item without index or score");
            }
            int index = item.index();
            if (index < 0 || index >= expected) {
                throw new RerankerException("reranker returned index " + index + " for " + expected + " texts");
            }
            if (!Double.isNaN(scores[index])) {
                throw new RerankerException("reranker returned index " + index + " twice");
            }
            if (!Double.isFinite(item.score())) {
                throw new RerankerException("reranker returned a score that is not a finite number");
            }
            scores[index] = item.score();
        }
        return scores;
    }

    private static boolean isTimeout(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException) {
                return true;
            }
        }
        return false;
    }

    /** Body of {@code POST /rerank}; {@code truncate} cuts texts longer than the model's 512 tokens instead of failing. */
    record RerankRequest(String query, List<String> texts, @JsonProperty("raw_scores") boolean rawScores,
                         boolean truncate) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RankedText(Integer index, Double score) {
    }

    /** Part of TEI's {@code GET /info}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RerankerInfo(@JsonProperty("model_id") String modelId, @JsonProperty("model_sha") String modelSha,
                               String version) {
    }
}
