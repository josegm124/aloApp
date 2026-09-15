package com.cead.meeting.infrastructure.s3;

import com.cead.meeting.application.port.UploadUrlIssuer;
import java.time.Duration;
import java.util.UUID;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

/**
 * §9: the caller (browser or MCP) uploads the original file directly to S3 with this URL - the
 * bytes never pass through a Lambda request/response body, so there's no MCP-stdio or Lambda
 * payload size limit to work around for a large document.
 */
public class S3PresignedUploadUrlIssuer implements UploadUrlIssuer {

    private static final Duration EXPIRY = Duration.ofMinutes(10);

    private final S3Presigner presigner;
    private final String bucketName;

    public S3PresignedUploadUrlIssuer(S3Presigner presigner, String bucketName) {
        this.presigner = presigner;
        this.bucketName = bucketName;
    }

    @Override
    public PresignedUpload issue(String userId, String documentId, String filename) {
        String s3Key = "meeting-documents/" + userId + "/" + documentId + "/" + sanitize(filename);

        PutObjectRequest putRequest = PutObjectRequest.builder().bucket(bucketName).key(s3Key).build();
        PutObjectPresignRequest presignRequest =
                PutObjectPresignRequest.builder().signatureDuration(EXPIRY).putObjectRequest(putRequest).build();

        String url = presigner.presignPutObject(presignRequest).url().toString();
        return new PresignedUpload(url, s3Key, "PUT");
    }

    /** Keeps the key a single safe path component per segment - same reasoning as ExportPathResolver's sanitizeSegment. */
    private static String sanitize(String filename) {
        String cleaned = (filename == null ? "" : filename).replace('/', '-').replace('\\', '-').strip();
        return cleaned.isEmpty() ? UUID.randomUUID() + ".bin" : cleaned;
    }
}
