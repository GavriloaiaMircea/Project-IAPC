package com.edupulse.retrievalpre.search;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Response of {@code GET /search}.
 *
 * @param query         the normalized query text that was searched
 * @param originalQuery the text as received, only when normalization changed it
 * @param k             number of chunks asked for
 * @param minScore      minimum similarity a chunk needed to be returned
 * @param filter        the applied filter in its validated form (e.g. {@code source eq "a.pdf" AND page gte 2}),
 *                      or {@code null} when the search was not filtered
 * @param count         number of chunks returned; 0 when nothing is relevant enough
 * @param results       chunks, most similar first
 */
public record SearchResult(
        String query,
        @JsonInclude(JsonInclude.Include.NON_NULL) String originalQuery,
        int k,
        double minScore,
        String filter,
        int count,
        List<SearchHit> results) {
}
