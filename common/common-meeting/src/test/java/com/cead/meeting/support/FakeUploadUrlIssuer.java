package com.cead.meeting.support;

import com.cead.meeting.application.port.UploadUrlIssuer;

public class FakeUploadUrlIssuer implements UploadUrlIssuer {

    @Override
    public PresignedUpload issue(String userId, String documentId, String filename) {
        return new PresignedUpload("https://fake-upload.example/" + documentId, "meeting-documents/" + userId + "/" + documentId + "/" + filename, "PUT");
    }
}
