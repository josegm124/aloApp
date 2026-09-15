package com.cead.meeting.application.document;

import com.cead.meeting.domain.document.MeetingDocument;
import com.cead.meeting.domain.document.MeetingDocumentRepository;
import com.cead.meeting.domain.exception.MeetingDocumentNotFoundException;

/** Ownership is enforced by construction: the repository port itself is always queried scoped by userId (§8). */
public class GetDocumentStatusUseCase {

    private final MeetingDocumentRepository documentRepository;

    public GetDocumentStatusUseCase(MeetingDocumentRepository documentRepository) {
        this.documentRepository = documentRepository;
    }

    public MeetingDocument execute(String userId, String documentId) {
        return documentRepository
                .findByUserIdAndDocumentId(userId, documentId)
                .orElseThrow(() -> new MeetingDocumentNotFoundException(documentId));
    }
}
