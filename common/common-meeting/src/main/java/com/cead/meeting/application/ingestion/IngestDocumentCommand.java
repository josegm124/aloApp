package com.cead.meeting.application.ingestion;

/** Identifies which already-uploaded, already-PENDING document to ingest. */
public record IngestDocumentCommand(String userId, String documentId) {
}
