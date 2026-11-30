package com.edupulse.retrievalpost.rerank;

import java.util.List;

/**
 * A reranked search request, with {@code k} and {@code n} already validated.
 *
 * @param query   {@code q} as received (validated by retrieval-pre)
 * @param k       chunks to return, at most {@code n}
 * @param n       candidates taken from retrieval-pre
 * @param filters {@code filter} parameters, passed on to retrieval-pre
 * @param match   {@code match} parameter, or {@code null}
 * @param rerank  {@code false} keeps the vector order (baseline for demos and the evaluation)
 */
public record RerankQuery(String query, int k, int n, List<String> filters, String match, boolean rerank) {

    public RerankQuery {
        if (k < 1 || k > n) {
            throw new IllegalArgumentException("need 1 <= k <= n, got k=" + k + ", n=" + n);
        }
        filters = filters == null ? List.of() : List.copyOf(filters);
    }
}
