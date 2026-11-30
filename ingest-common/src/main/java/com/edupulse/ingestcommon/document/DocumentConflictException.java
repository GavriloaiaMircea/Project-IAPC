package com.edupulse.ingestcommon.document;

/**
 * A document with the same name but different content is already stored.
 * Replacing it is the update/versioning process (S1T2, S2T2), not plain ingestion.
 */
public class DocumentConflictException extends RuntimeException {

    private final String docId;

    public DocumentConflictException(String docId, String source) {
        super("Document '" + source + "' (" + docId + ") is already ingested with different content");
        this.docId = docId;
    }

    public String getDocId() {
        return docId;
    }
}
