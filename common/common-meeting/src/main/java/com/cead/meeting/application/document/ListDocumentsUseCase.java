package com.cead.meeting.application.document;

import com.cead.meeting.domain.document.MeetingDocument;
import com.cead.meeting.domain.document.MeetingDocumentRepository;
import java.util.List;

public class ListDocumentsUseCase {

    private final MeetingDocumentRepository documentRepository;

    public ListDocumentsUseCase(MeetingDocumentRepository documentRepository) {
        this.documentRepository = documentRepository;
    }

    public List<MeetingDocument> execute(String userId) {
        return documentRepository.findByUserId(userId);
    }
}
