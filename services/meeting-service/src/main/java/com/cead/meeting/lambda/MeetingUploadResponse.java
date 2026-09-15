package com.cead.meeting.lambda;

import com.cead.meeting.application.document.RegisterDocumentUploadUseCase.RegisterDocumentUploadResult;

public record MeetingUploadResponse(String documentId, String uploadUrl, String uploadMethod) {

    public static MeetingUploadResponse from(RegisterDocumentUploadResult result) {
        return new MeetingUploadResponse(result.documentId(), result.uploadUrl(), result.uploadMethod());
    }
}
