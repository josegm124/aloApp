package com.cead.meeting.lambda;

import com.cead.meeting.domain.document.MeetingDocument;

public record MeetingDocumentResponse(
        String documentId,
        String filename,
        String status,
        int chunkCount,
        String failureReason,
        String createdAt,
        String updatedAt) {

    public static MeetingDocumentResponse from(MeetingDocument document) {
        return new MeetingDocumentResponse(
                document.documentId(),
                document.originalFilename(),
                document.status().name(),
                document.chunkCount(),
                document.failureReason(),
                document.createdAt().toString(),
                document.updatedAt().toString());
    }
}
