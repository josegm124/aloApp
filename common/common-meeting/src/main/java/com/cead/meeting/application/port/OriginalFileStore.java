package com.cead.meeting.application.port;

/**
 * The original uploaded file (§10 - retained for V1, to allow reindexing/recovery). Every method
 * is scoped by userId + documentId together, same tenant-isolation discipline as
 * {@link VectorIndexRepository}.
 */
public interface OriginalFileStore {

    byte[] read(String userId, String documentId, String s3Key);

    void delete(String userId, String documentId, String s3Key);
}
