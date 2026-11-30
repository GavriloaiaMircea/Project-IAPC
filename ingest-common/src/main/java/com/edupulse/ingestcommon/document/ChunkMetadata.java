package com.edupulse.ingestcommon.document;

/**
 * Metadata keys stored with every chunk in the vector store.
 * <p>
 * Every chunk has the base keys. Chunks fetched from the internet (ingest-dynamic) also have
 * {@link #SOURCE_URL} and {@link #FETCHED_AT}.
 */
public final class ChunkMetadata {

    public static final String DOC_ID = "doc_id";
    public static final String VERSION = "version";
    public static final String SOURCE = "source";
    public static final String PAGE = "page";
    public static final String CHUNK_INDEX = "chunk_index";
    public static final String CHECKSUM = "checksum";

    /** URL the document was ingested from, normalized (lower-case host, no fragment). */
    public static final String SOURCE_URL = "source_url";
    /** When the document was downloaded, ISO-8601 in UTC, e.g. {@code 2026-11-30T10:15:30Z}. */
    public static final String FETCHED_AT = "fetched_at";

    private ChunkMetadata() {
    }
}
