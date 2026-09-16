package com.cead.meeting.infrastructure.aws;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.auth.credentials.AwsCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.signer.Aws4Signer;
import software.amazon.awssdk.auth.signer.params.Aws4SignerParams;
import software.amazon.awssdk.http.SdkHttpFullRequest;
import software.amazon.awssdk.http.SdkHttpMethod;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sts.StsClient;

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

    private static final Logger log = LoggerFactory.getLogger(SigV4HttpClient.class);

    private final Region region;
    private final AwsCredentialsProvider credentialsProvider;
    private final HttpClient httpClient;
    private volatile String cachedCallerIdentityArn;

    public SigV4HttpClient(String region, AwsCredentialsProvider credentialsProvider) {
        this.region = Region.of(region);
        this.credentialsProvider = credentialsProvider;
        this.httpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5)).build();
    }

    /**
     * Diagnostic only (2026-09-16 OpenSearch 403 investigation) - confirms the ACTUALLY-effective
     * IAM principal at signing time via STS GetCallerIdentity, rather than assuming the synthesized
     * CDK policy matches what Lambda really vends at runtime. Cached after first call (cheap, ARNs
     * don't change mid-execution-environment-lifetime). Safe to log: an ARN is not a credential.
     */
    private String callerIdentityArn() {
        if (cachedCallerIdentityArn == null) {
            try (StsClient sts = StsClient.builder().region(region).credentialsProvider(credentialsProvider).build()) {
                cachedCallerIdentityArn = sts.getCallerIdentity().arn();
            } catch (RuntimeException e) {
                cachedCallerIdentityArn = "UNAVAILABLE: " + e.getClass().getSimpleName() + ": " + e.getMessage();
            }
        }
        return cachedCallerIdentityArn;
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
        SignedRequest signed = sign(method, uri, signingServiceName, bodyJson);
        try {
            HttpResponse<String> response = httpClient.send(signed.httpRequest(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                logDiagnostics(method, uri, signingServiceName, signed, response);
            }
            return response;
        } catch (java.io.IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new SigV4RequestException("Failed to reach " + uri, e);
        }
    }

    /**
     * Diagnostic only (2026-09-16 OpenSearch 403 investigation). Deliberately excludes the
     * Authorization/X-Amz-Security-Token header VALUES (never logs credential/signature material) -
     * only their names (via signed.headerNames()), plus the response's own headers (never
     * credential-bearing - they come from the server, not from us) and body (already logged
     * elsewhere by callers on failure; repeated here for a single consolidated diagnostic line).
     */
    private void logDiagnostics(SdkHttpMethod method, URI uri, String signingServiceName, SignedRequest signed, HttpResponse<String> response) {
        log.warn(
                "SIGV4_DIAG status={} hint={} method={} path={} host={} region={} service={} callerArn={} "
                        + "signedHeaderNames={} responseHeaders={} body={}",
                response.statusCode(),
                response.headers().firstValue("x-aoss-response-hint").orElse("(none)"),
                method,
                uri.getPath(),
                signed.host(),
                region,
                signingServiceName,
                callerIdentityArn(),
                signed.headerNames(),
                response.headers().map(),
                response.body());
    }

    private record SignedRequest(HttpRequest httpRequest, String host, java.util.Set<String> headerNames) {}

    private SignedRequest sign(SdkHttpMethod method, URI uri, String signingServiceName, String bodyJson) {
        byte[] bodyBytes = bodyJson.getBytes(StandardCharsets.UTF_8);
        // OpenSearch Serverless specifically requires x-amz-content-sha256 as an explicit signed
        // header - confirmed via AWS's own troubleshooting doc (serverless-troubleshooting.html):
        // "If you omit this header, OpenSearch Serverless can't validate the signature." Aws4Signer
        // (the generic signer, as opposed to AwsS3V4Signer) does NOT add this header on its own -
        // confirmed live: every aoss call's signedHeaderNames omitted it. Adding it explicitly
        // BEFORE signing so the signer includes it in the canonical request/signed-headers list,
        // not just the final wire request (which would sign one thing and send another).
        String contentSha256 = sha256Hex(bodyBytes);
        SdkHttpFullRequest unsigned =
                SdkHttpFullRequest.builder()
                        .method(method)
                        .uri(uri)
                        .putHeader("Content-Type", "application/json")
                        .putHeader("x-amz-content-sha256", contentSha256)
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
        String signedHost = signed.firstMatchingHeader("Host").orElse("(missing)");
        return new SignedRequest(builder.build(), signedHost, signed.headers().keySet());
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static class SigV4RequestException extends RuntimeException {
        public SigV4RequestException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
