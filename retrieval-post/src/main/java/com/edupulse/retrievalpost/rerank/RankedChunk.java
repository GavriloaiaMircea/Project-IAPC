package com.edupulse.retrievalpost.rerank;

import com.edupulse.retrievalpost.candidates.Candidate;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One returned chunk with both rankings, so a demo shows how the order changed.
 *
 * @param rank         1-based position in this response
 * @param originalRank 1-based position in the vector search (retrieval-pre)
 * @param score        vector similarity from retrieval-pre
 * @param rerankScore  cross-encoder relevance (0 to 1); absent when the chunks were not reranked
 */
public record RankedChunk(
        int rank,
        int originalRank,
        String content,
        Double score,
        @JsonInclude(JsonInclude.Include.NON_NULL) Double rerankScore,
        @JsonProperty("doc_id") String docId,
        String source,
        Integer page,
        @JsonProperty("chunk_index") Integer chunkIndex,
        @JsonProperty("source_url") @JsonInclude(JsonInclude.Include.NON_NULL) String sourceUrl) {

    static RankedChunk of(int rank, int originalRank, Candidate candidate, Double rerankScore) {
        return new RankedChunk(rank, originalRank, candidate.content(), candidate.score(), rerankScore,
                candidate.docId(), candidate.source(), candidate.page(), candidate.chunkIndex(), candidate.sourceUrl());
    }
}
