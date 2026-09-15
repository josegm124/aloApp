package com.cead.meeting.domain.document;

import java.time.Instant;

/**
 * Control-plane metadata for one uploaded document - never the document content itself (that's
 * the original file in {@code OriginalFileStore} and the indexed chunks in OpenSearch). {@code
 * userId} is the tenant boundary: every read/write path this type flows through must scope by it,
 * never trust a caller-supplied one instead (§8).
 */
public record MeetingDocument(
        String documentId,
        String userId,
        String originalFilename,
        String s3Key,
        DocumentStatus status,
        String failureReason,
        int chunkCount,
        Instant createdAt,
        Instant updatedAt) {

    public MeetingDocument withStatus(DocumentStatus newStatus, Instant now) {
        return new MeetingDocument(
                documentId, userId, originalFilename, s3Key, newStatus, null, chunkCount, createdAt, now);
    }

    public MeetingDocument withFailure(String reason, Instant now) {
        return new MeetingDocument(
                documentId, userId, originalFilename, s3Key, DocumentStatus.FAILED, reason, chunkCount, createdAt, now);
    }

    public MeetingDocument withReady(int indexedChunkCount, Instant now) {
        return new MeetingDocument(
                documentId, userId, originalFilename, s3Key, DocumentStatus.READY, null, indexedChunkCount, createdAt, now);
    }
}
