package com.edupulse.ingestcommon.document;

/**
 * Outcome of ingesting one document (a file or a URL).
 *
 * @param docId      stable document id (null when the name or URL itself was invalid)
 * @param source     file name, or the URL for web documents
 * @param status     what happened
 * @param chunkCount chunks stored for the document after this call
 * @param message    human-readable detail
 */
public record IngestionResult(String docId, String source, Status status, int chunkCount, String message) {

    public enum Status {
        /** New document parsed, embedded and stored. */
        INGESTED,
        /** Same document with the same checksum is already stored; nothing was done. */
        SKIPPED,
        /** The document could not be ingested (only used for batch ingestion). */
        FAILED
    }
}
