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

    private final Region region;
    private final AwsCredentialsProvider credentialsProvider;
    private final HttpClient httpClient;

    public SigV4HttpClient(String region, AwsCredentialsProvider credentialsProvider) {
        this.region = Region.of(region);
        this.credentialsProvider = credentialsProvider;
        this.httpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5)).build();
    }

    public HttpResponse<String> post(URI uri, String signingServiceName, String bodyJson) {
        try {
            HttpRequest request = sign(uri, signingServiceName, bodyJson);
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (java.io.IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new SigV4RequestException("Failed to reach " + uri, e);
        }
    }

    private HttpRequest sign(URI uri, String signingServiceName, String bodyJson) {
        byte[] bodyBytes = bodyJson.getBytes(StandardCharsets.UTF_8);
        SdkHttpFullRequest unsigned =
                SdkHttpFullRequest.builder()
                        .method(SdkHttpMethod.POST)
                        .uri(uri)
                        .putHeader("Content-Type", "application/json")
                        .contentStreamProvider(() -> new ByteArrayInputStream(bodyBytes))
                        .build();

        AwsCredentials credentials = credentialsProvider.resolveCredentials();
        Aws4SignerParams signerParams =
                Aws4SignerParams.builder().signingName(signingServiceName).signingRegion(region).awsCredentials(credentials).build();
        SdkHttpFullRequest signed = Aws4Signer.create().sign(unsigned, signerParams);

        HttpRequest.Builder builder =
                HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(15)).POST(HttpRequest.BodyPublishers.ofByteArray(bodyBytes));
        signed.headers()
                .forEach(
                        (name, values) -> {
                            if (!"host".equalsIgnoreCase(name) && !"content-length".equalsIgnoreCase(name)) {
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
