package com.cead.meeting.domain.exception;

/** No document with this id exists for this user - deliberately identical whether it never existed or belongs to someone else (§8: never confirm another tenant's document exists). */
public class MeetingDocumentNotFoundException extends RuntimeException {
    public MeetingDocumentNotFoundException(String documentId) {
        super("No document found: " + documentId);
    }
}
