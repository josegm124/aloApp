package com.cead.meeting.domain.document;

import java.util.List;
import java.util.Optional;

/** Control-plane storage port for document metadata - partitioned by userId (§7: DynamoDB = control plane). */
public interface MeetingDocumentRepository {

    void save(MeetingDocument document);

    /** Scoped by userId - never returns another tenant's document, so callers can't accidentally skip the ownership check. */
    Optional<MeetingDocument> findByUserIdAndDocumentId(String userId, String documentId);

    List<MeetingDocument> findByUserId(String userId);

    void delete(String userId, String documentId);
}
