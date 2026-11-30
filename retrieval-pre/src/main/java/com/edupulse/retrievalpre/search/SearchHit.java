package com.edupulse.retrievalpre.search;

import com.edupulse.ingestcommon.document.ChunkMetadata;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.ai.document.Document;

import java.util.Map;

/**
 * One chunk found by the search. JSON names match the metadata keys, so they are the same names
 * that are used in filters. {@code source_url} is only present for internet sources.
 */
public record SearchHit(
        String content,
        Double score,
        @JsonProperty("doc_id") String docId,
        String source,
        Integer page,
        @JsonProperty("chunk_index") Integer chunkIndex,
        @JsonProperty("source_url") @JsonInclude(JsonInclude.Include.NON_NULL) String sourceUrl) {

    public static SearchHit from(Document document) {
        Map<String, Object> metadata = document.getMetadata();
        return new SearchHit(
                document.getText(),
                document.getScore(),
                text(metadata.get(ChunkMetadata.DOC_ID)),
                text(metadata.get(ChunkMetadata.SOURCE)),
                number(metadata.get(ChunkMetadata.PAGE)),
                number(metadata.get(ChunkMetadata.CHUNK_INDEX)),
                text(metadata.get(ChunkMetadata.SOURCE_URL)));
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static Integer number(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        return value == null ? null : Integer.valueOf(value.toString());
    }
}
