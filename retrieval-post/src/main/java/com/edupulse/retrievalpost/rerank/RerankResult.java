package com.edupulse.retrievalpost.rerank;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Response of {@code GET /search} on retrieval-post.
 *
 * @param query         normalized query (as searched by retrieval-pre and given to the reranker)
 * @param originalQuery query as received, only when retrieval-pre normalized it
 * @param filter        applied filter in its validated form, or {@code null}
 * @param k             chunks asked for
 * @param n             candidates asked from retrieval-pre
 * @param rerank        whether reranking was requested
 * @param reranked      whether the order comes from the reranker; {@code false} with rerank requested
 *                      means the reranker failed (see {@code rerankError}) or there was nothing to rerank
 * @param rerankError   why the original order was kept, only after a reranker failure
 * @param model         reranker model, only when reranking was requested
 * @param candidates    candidates returned by retrieval-pre (at most {@code n})
 * @param count         chunks returned (at most {@code k})
 * @param latencyMs     time spent in the search, in the reranker and in total, in milliseconds
 * @param results       chunks, best first
 */
public record RerankResult(
        String query,
        @JsonInclude(JsonInclude.Include.NON_NULL) String originalQuery,
        String filter,
        int k,
        int n,
        boolean rerank,
        boolean reranked,
        @JsonInclude(JsonInclude.Include.NON_NULL) String rerankError,
        @JsonInclude(JsonInclude.Include.NON_NULL) String model,
        int candidates,
        int count,
        Latency latencyMs,
        List<RankedChunk> results) {

    /**
     * @param search time of the retrieval-pre call (embedding + vector search)
     * @param rerank time of the reranker call, absent when the reranker was not called
     * @param total  time of the whole request
     */
    public record Latency(long search, @JsonInclude(JsonInclude.Include.NON_NULL) Long rerank, long total) {
    }
}
