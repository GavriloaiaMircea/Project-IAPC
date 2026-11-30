package com.edupulse.ingestcommon.document;

import com.edupulse.ingestcommon.chunk.Chunk;
import org.springframework.ai.document.Document;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns chunks into Spring AI documents with the shared metadata schema, ready for the vector store.
 */
public final class ChunkDocuments {

    /** Every document is stored as version 1; versioning is a later task. */
    public static final int INITIAL_VERSION = 1;

    private ChunkDocuments() {
    }

    /**
     * @param docId         stable document id
     * @param source        file name, or a short name for web documents
     * @param checksum      SHA-256 of the content
     * @param chunks        chunks of the document, in order
     * @param extraMetadata keys added to every chunk (e.g. source_url, fetched_at); may be empty
     */
    public static List<Document> toDocuments(String docId, String source, String checksum, List<Chunk> chunks,
                                             Map<String, Object> extraMetadata) {
        return chunks.stream()
                .map(chunk -> toDocument(docId, source, checksum, chunk, extraMetadata))
                .toList();
    }

    private static Document toDocument(String docId, String source, String checksum, Chunk chunk,
                                       Map<String, Object> extraMetadata) {
        Map<String, Object> metadata = new HashMap<>(extraMetadata);
        metadata.put(ChunkMetadata.DOC_ID, docId);
        metadata.put(ChunkMetadata.VERSION, INITIAL_VERSION);
        metadata.put(ChunkMetadata.SOURCE, source);
        metadata.put(ChunkMetadata.PAGE, chunk.pageNumber());
        metadata.put(ChunkMetadata.CHUNK_INDEX, chunk.chunkIndex());
        metadata.put(ChunkMetadata.CHECKSUM, checksum);
        return Document.builder()
                .id(DocumentIdentity.chunkId(docId, INITIAL_VERSION, chunk.chunkIndex()).toString())
                .text(chunk.text())
                .metadata(metadata)
                .build();
    }
}
