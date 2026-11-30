package com.edupulse.ingestcommon.document;

import com.edupulse.ingestcommon.chunk.Chunk;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ChunkDocumentsTest {

    @Test
    void addsBaseMetadataAndDeterministicIdsToEveryChunk() {
        List<Chunk> chunks = List.of(new Chunk("first", 1, 0), new Chunk("second", 2, 1));

        List<Document> documents = ChunkDocuments.toDocuments("doc-1", "GDPR.pdf", "abc", chunks, Map.of());

        assertThat(documents).hasSize(2);
        assertThat(documents.get(1).getText()).isEqualTo("second");
        assertThat(documents.get(1).getMetadata()).containsExactlyInAnyOrderEntriesOf(Map.of(
                ChunkMetadata.DOC_ID, "doc-1",
                ChunkMetadata.VERSION, ChunkDocuments.INITIAL_VERSION,
                ChunkMetadata.SOURCE, "GDPR.pdf",
                ChunkMetadata.PAGE, 2,
                ChunkMetadata.CHUNK_INDEX, 1,
                ChunkMetadata.CHECKSUM, "abc"));
        assertThat(documents.get(1).getId()).isEqualTo(DocumentIdentity.chunkId("doc-1", 1, 1).toString());
    }

    @Test
    void addsExtraMetadataButNeverOverridesBaseKeys() {
        Map<String, Object> extra = Map.of(
                ChunkMetadata.SOURCE_URL, "https://example.org/page",
                ChunkMetadata.FETCHED_AT, "2026-11-30T10:00:00Z",
                ChunkMetadata.DOC_ID, "spoofed");

        Document document = ChunkDocuments.toDocuments("doc-1", "example.org/page", "abc",
                List.of(new Chunk("text", 1, 0)), extra).getFirst();

        assertThat(document.getMetadata())
                .containsEntry(ChunkMetadata.SOURCE_URL, "https://example.org/page")
                .containsEntry(ChunkMetadata.FETCHED_AT, "2026-11-30T10:00:00Z")
                .containsEntry(ChunkMetadata.DOC_ID, "doc-1");
    }
}
