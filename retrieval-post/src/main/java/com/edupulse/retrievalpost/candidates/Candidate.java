package com.edupulse.retrievalpost.candidates;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One chunk returned by retrieval-pre, with its vector similarity. JSON names are those of
 * retrieval-pre (the metadata keys).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Candidate(
        String content,
        Double score,
        @JsonProperty("doc_id") String docId,
        String source,
        Integer page,
        @JsonProperty("chunk_index") Integer chunkIndex,
        @JsonProperty("source_url") String sourceUrl) {
}
