package com.cead.meeting.application.port;

/** Mints a short-lived, tenant-scoped presigned URL the caller uploads the original file to directly - keeps the file off the request/response body entirely (no MCP stdio / Lambda payload size limit to work around). */
public interface UploadUrlIssuer {

    record PresignedUpload(String url, String s3Key, String method) {}

    PresignedUpload issue(String userId, String documentId, String filename);
}
