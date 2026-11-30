package com.edupulse.retrievalpost.candidates;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * The top-N answer of retrieval-pre ({@code GET /search}).
 *
 * @param query         normalized query that was searched (also the text given to the reranker)
 * @param originalQuery query as sent, only when retrieval-pre normalized it
 * @param filter        applied filter in its validated form, or {@code null}
 * @param results       chunks, most similar first
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CandidateList(String query, String originalQuery, String filter, List<Candidate> results) {

    public CandidateList {
        results = results == null ? List.of() : List.copyOf(results);
    }
}
