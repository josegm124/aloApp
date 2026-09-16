package com.cead.meeting.infrastructure.aws;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import software.amazon.awssdk.auth.credentials.AwsCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.signer.Aws4Signer;
import software.amazon.awssdk.auth.signer.params.Aws4SignerParams;
import software.amazon.awssdk.http.SdkHttpFullRequest;
import software.amazon.awssdk.http.SdkHttpMethod;
import software.amazon.awssdk.regions.Region;

/**
 * Signs and sends a POST request with SigV4, shared by every AWS-service-over-HTTPS call this
 * module makes (the embedding-service Function URL, signing name "lambda"; the OpenSearch
 * Serverless data plane, signing name "aoss") - both need identity-based IAM auth instead of a
 * shared secret, and neither has a first-class typed AWS SDK client for this operation.
 */
public class SigV4HttpClient {

    static {
        // java.net.http.HttpClient normally derives its own Host header from the request URI and
        // refuses to let callers set one explicitly (Host is a "restricted header"). That's fine
        // for ordinary requests, but SigV4's canonical request is signed against a specific Host
        // header value computed by the AWS SDK's own URI handling - if that value and Java's own
        // derived Host header ever diverge (e.g. any difference in how each library normalizes the
        // authority), the signature no longer matches what the server receives and AWS rejects the
        // request with a generic 403 "Forbidden" at the edge, before the target Lambda ever runs -
        // confirmed live (embedding-service Function URL, AuthType=AWS_IAM) via CloudWatch: the
        // signed request was well-formed (Authorization/X-Amz-Date/X-Amz-Security-Token all
        // present) and the target Lambda's log group didn't exist at all, meaning AWS's own
        // signature check rejected it before invocation. This system property lets us send the
        // EXACT Host value that was actually signed instead of trusting two independent derivations
        // to agree. Must be set before the JVM's HttpClient implementation class is first touched,
        // hence a static initializer on the one class in this module that constructs HttpClient.
        System.setProperty("jdk.httpclient.allowRestrictedHeaders", "host");
    }

    private final Region region;
    private final AwsCredentialsProvider credentialsProvider;
    private final HttpClient httpClient;

    public SigV4HttpClient(String region, AwsCredentialsProvider credentialsProvider) {
        this.region = Region.of(region);
        this.credentialsProvider = credentialsProvider;
        this.httpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5)).build();
    }

    public HttpResponse<String> post(URI uri, String signingServiceName, String bodyJson) {
        return send(SdkHttpMethod.POST, uri, signingServiceName, bodyJson);
    }

    /**
     * OpenSearch's index-creation API (PUT /{index}) genuinely requires PUT, not POST - confirmed
     * live: {@link OpenSearchServerlessVectorIndexRepository#ensureIndexExists()} was sending POST
     * (this class's only method until this fix), OpenSearch had no matching POST route for that
     * path and returned 404 (silently swallowed there as a WARN, not a thrown exception), the index
     * was consequently never actually created, and every subsequent bulk-index write into that
     * still-nonexistent index was then rejected with 403 by the access policy engine - a single
     * root cause masquerading as two different-looking failures at two different call sites.
     */
    public HttpResponse<String> put(URI uri, String signingServiceName, String bodyJson) {
        return send(SdkHttpMethod.PUT, uri, signingServiceName, bodyJson);
    }

    private HttpResponse<String> send(SdkHttpMethod method, URI uri, String signingServiceName, String bodyJson) {
        try {
            HttpRequest request = sign(method, uri, signingServiceName, bodyJson);
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (java.io.IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new SigV4RequestException("Failed to reach " + uri, e);
        }
    }

    private HttpRequest sign(SdkHttpMethod method, URI uri, String signingServiceName, String bodyJson) {
        byte[] bodyBytes = bodyJson.getBytes(StandardCharsets.UTF_8);
        SdkHttpFullRequest unsigned =
                SdkHttpFullRequest.builder()
                        .method(method)
                        .uri(uri)
                        .putHeader("Content-Type", "application/json")
                        .contentStreamProvider(() -> new ByteArrayInputStream(bodyBytes))
                        .build();

        AwsCredentials credentials = credentialsProvider.resolveCredentials();
        Aws4SignerParams signerParams =
                Aws4SignerParams.builder().signingName(signingServiceName).signingRegion(region).awsCredentials(credentials).build();
        SdkHttpFullRequest signed = Aws4Signer.create().sign(unsigned, signerParams);

        // 15s, then 25s, were both too short for the embedding-service Function URL's cold start
        // (loading the ~1.1GB sentence-transformers model into a fresh container) - confirmed live
        // via CloudWatch that a cold MeetingEmbeddingFunction can take close to its own 90s Lambda
        // timeout to finish initializing. 95s gives it slightly more room than its own timeout so
        // this client never gives up before the Lambda itself would; a warm embedding container
        // (the common case) responds in well under a second either way. MeetingIngestFunction's own
        // 120s Lambda timeout has room for this; MeetingAskFunction's 30s does not (bounded by API
        // Gateway's own non-configurable 29s integration ceiling regardless) - see PlatformStack's
        // comment on meetingAskFn for why that's a deliberate, documented limitation, not a bug here.
        HttpRequest.Builder builder =
                HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofSeconds(95))
                        .method(method.name(), HttpRequest.BodyPublishers.ofByteArray(bodyBytes));
        signed.headers()
                .forEach(
                        (name, values) -> {
                            // content-length is still excluded - BodyPublishers.ofByteArray already
                            // computes the correct one from the exact same bodyBytes, and
                            // java.net.http still refuses to let it be set explicitly even with the
                            // restricted-headers override above (that override only covers Host).
                            if (!"content-length".equalsIgnoreCase(name)) {
                                values.forEach(v -> builder.header(name, v));
                            }
                        });
        return builder.build();
    }

    public static class SigV4RequestException extends RuntimeException {
        public SigV4RequestException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
