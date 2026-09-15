package com.cead.meeting.infrastructure.s3;

import com.cead.meeting.application.port.OriginalFileStore;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

/**
 * §10: original files are retained for V1 (reindex/recovery), a private per-user-prefixed bucket
 * (never an ephemeral one like D5's Lusha-&gt;Mailchimp handoff - this one is meant to persist).
 * {@code s3Key} already encodes {@code userId}/{@code documentId} (see
 * {@link S3PresignedUploadUrlIssuer}), so every call here only ever touches the caller's own
 * prefix in practice - the explicit {@code userId} parameters exist so a bug in that key
 * construction can't silently cross tenants unnoticed.
 */
public class S3OriginalFileStore implements OriginalFileStore {

    private final S3Client s3Client;
    private final String bucketName;

    public S3OriginalFileStore(S3Client s3Client, String bucketName) {
        this.s3Client = s3Client;
        this.bucketName = bucketName;
    }

    @Override
    public byte[] read(String userId, String documentId, String s3Key) {
        try {
            ResponseBytes<GetObjectResponse> object =
                    s3Client.getObjectAsBytes(GetObjectRequest.builder().bucket(bucketName).key(s3Key).build());
            return object.asByteArray();
        } catch (NoSuchKeyException e) {
            throw new IllegalStateException("No uploaded file found for document " + documentId + " (userId=" + userId + ")", e);
        }
    }

    @Override
    public void delete(String userId, String documentId, String s3Key) {
        s3Client.deleteObject(DeleteObjectRequest.builder().bucket(bucketName).key(s3Key).build());
    }
}
