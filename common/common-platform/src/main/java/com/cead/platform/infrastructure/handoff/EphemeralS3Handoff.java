package com.cead.platform.infrastructure.handoff;

import java.nio.file.Path;
import java.util.UUID;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

/**
 * The Lusha-&gt;Mailchimp cross-Lambda file handoff (D5): each Lambda's own {@code /tmp} is
 * per-invocation and per-function, so a file the Lusha export Lambda writes is invisible to the
 * Mailchimp import Lambda's {@code /tmp} - S3 is the only thing both can reach. Strictly
 * upload-process-discard: nothing here is a data store. The bucket itself also carries a 24-hour
 * lifecycle expiration as a backstop (see {@code PlatformStack}), in case a caller's own {@link
 * #delete(String)} is skipped by a crash.
 *
 * <p>Deliberately its own narrow package - not {@code infrastructure.aws} - so only
 * lusha-service's and mailchimp-service's Lambda contexts scan it. The bucket name is read lazily,
 * per call, specifically so that a Lambda which merely loads this bean (by scanning the package)
 * but never calls {@link #upload}/{@link #downloadTo}/{@link #delete} never fails its cold start
 * over a bucket-name environment variable it was never given - the same IAM/env-scoping mistake
 * already made twice elsewhere in this project (see {@code GetSubscriptionStatusFunction}'s and
 * the Stripe webhook secret's regression tests).
 */
@Component
public class EphemeralS3Handoff {

    private static final String BUCKET_ENV_VAR = "LUSHA_MAILCHIMP_HANDOFF_BUCKET_NAME";

    private final S3Client s3Client;

    public EphemeralS3Handoff(S3Client s3Client) {
        this.s3Client = s3Client;
    }

    /** Uploads {@code localFile} under {@code keyPrefix}/&lt;random&gt;-&lt;file name&gt; and returns the key. */
    public String upload(String keyPrefix, Path localFile) {
        String key = keyPrefix + "/" + UUID.randomUUID() + "-" + localFile.getFileName();
        s3Client.putObject(
                PutObjectRequest.builder().bucket(bucketName()).key(key).build(), RequestBody.fromFile(localFile));
        return key;
    }

    /** Downloads {@code key} to {@code destination}, overwriting it if present. */
    public void downloadTo(String key, Path destination) {
        s3Client.getObject(GetObjectRequest.builder().bucket(bucketName()).key(key).build(), destination);
    }

    /** Deletes {@code key}. Safe to call even if it was already removed (by the caller or by the lifecycle rule). */
    public void delete(String key) {
        s3Client.deleteObject(DeleteObjectRequest.builder().bucket(bucketName()).key(key).build());
    }

    public String bucketName() {
        String bucket = System.getenv(BUCKET_ENV_VAR);
        if (bucket == null || bucket.isBlank()) {
            throw new IllegalStateException(
                    BUCKET_ENV_VAR + " is not configured for this Lambda - it should not be handling an S3 handoff.");
        }
        return bucket;
    }
}
