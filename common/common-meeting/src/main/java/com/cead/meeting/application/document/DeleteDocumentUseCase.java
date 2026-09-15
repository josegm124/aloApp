package com.cead.meeting.application.document;

import com.cead.meeting.application.port.OriginalFileStore;
import com.cead.meeting.application.port.VectorIndexRepository;
import com.cead.meeting.domain.document.MeetingDocument;
import com.cead.meeting.domain.document.MeetingDocumentRepository;
import com.cead.meeting.domain.exception.MeetingDocumentNotFoundException;

/**
 * Removes a document completely: indexed chunks, the original file, then the control-plane
 * record - in that order, so a failure partway through never leaves the metadata record pointing
 * at already-deleted data. Ownership enforced the same way as {@link GetDocumentStatusUseCase}.
 */
public class DeleteDocumentUseCase {

    private final MeetingDocumentRepository documentRepository;
    private final VectorIndexRepository vectorIndex;
    private final OriginalFileStore fileStore;

    public DeleteDocumentUseCase(
            MeetingDocumentRepository documentRepository, VectorIndexRepository vectorIndex, OriginalFileStore fileStore) {
        this.documentRepository = documentRepository;
        this.vectorIndex = vectorIndex;
        this.fileStore = fileStore;
    }

    public void execute(String userId, String documentId) {
        MeetingDocument document =
                documentRepository
                        .findByUserIdAndDocumentId(userId, documentId)
                        .orElseThrow(() -> new MeetingDocumentNotFoundException(documentId));

        vectorIndex.deleteByDocument(userId, documentId);
        fileStore.delete(userId, documentId, document.s3Key());
        documentRepository.delete(userId, documentId);
    }
}
