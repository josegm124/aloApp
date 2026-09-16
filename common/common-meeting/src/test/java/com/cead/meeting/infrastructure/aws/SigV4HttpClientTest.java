package com.cead.meeting.infrastructure.aws;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpResponse;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsSessionCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;

/**
 * Regression test for a real, live-confirmed bug (Stage 3 E2E, 2026-09-16): the embedding-service
 * Function URL (AuthType=AWS_IAM) rejected every signed request with a 403 at AWS's own edge - the
 * target Lambda's CloudWatch log group didn't even exist, meaning AWS's SigV4 signature check
 * failed before invocation. Root cause: java.net.http.HttpClient derives its own Host header from
 * the request URI (Host is a "restricted header" it won't let callers set), which can diverge from
 * the Host value the AWS SDK actually signed - once they disagree, the signature no longer matches
 * what the server receives. Fixed by explicitly sending the signed Host value (via the documented
 * jdk.httpclient.allowRestrictedHeaders override) instead of trusting two independent derivations
 * to agree.
 */
class SigV4HttpClientTest {

    private MockWebServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = new MockWebServer();
        server.start();
    }

    @AfterEach
    void stopServer() throws IOException {
        server.shutdown();
    }

    @Test
    void sendsExactlyOneHostHeaderMatchingTheSignedRequestNotJavasOwnDerivation() throws InterruptedException {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        SigV4HttpClient client =
                new SigV4HttpClient(
                        "us-east-1",
                        StaticCredentialsProvider.create(
                                AwsSessionCredentials.create("AKIAFAKE", "secretFake", "sessionTokenFake")));

        HttpResponse<String> response = client.post(server.url("/embed").uri(), "lambda", "{\"question\":\"hi\"}");

        assertThat(response.statusCode()).isEqualTo(200);
        RecordedRequest recorded = server.takeRequest();
        // Exactly one Host header - the restricted-header override must not cause java.net.http to
        // send both its own auto-derived Host AND the explicitly-set signed one.
        assertThat(recorded.getHeaders().values("Host")).hasSize(1);
        assertThat(recorded.getHeader("Host")).isEqualTo(server.url("/").host() + ":" + server.getPort());
    }

    @Test
    void includesSessionTokenAndAuthorizationHeadersWhenCredentialsAreSessionScoped() throws InterruptedException {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        SigV4HttpClient client =
                new SigV4HttpClient(
                        "us-east-1",
                        StaticCredentialsProvider.create(
                                AwsSessionCredentials.create("AKIAFAKE", "secretFake", "sessionTokenFake")));

        client.post(server.url("/embed").uri(), "lambda", "{}");

        RecordedRequest recorded = server.takeRequest();
        assertThat(recorded.getHeader("X-Amz-Security-Token")).isEqualTo("sessionTokenFake");
        assertThat(recorded.getHeader("Authorization")).contains("AKIAFAKE").contains("Signature=");
        assertThat(recorded.getHeader("X-Amz-Date")).isNotBlank();
    }

    @Test
    void putSendsAGenuinePutRequestNotPost() throws InterruptedException {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        SigV4HttpClient client =
                new SigV4HttpClient(
                        "us-east-1",
                        StaticCredentialsProvider.create(
                                AwsSessionCredentials.create("AKIAFAKE", "secretFake", "sessionTokenFake")));

        HttpResponse<String> response = client.put(server.url("/meeting-chunks").uri(), "aoss", "{\"mappings\":{}}");

        assertThat(response.statusCode()).isEqualTo(200);
        RecordedRequest recorded = server.takeRequest();
        assertThat(recorded.getMethod()).isEqualTo("PUT");
        assertThat(recorded.getPath()).isEqualTo("/meeting-chunks");
    }

    @Test
    void sendsTheExactBodyBytesThatWereSigned() throws InterruptedException {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        SigV4HttpClient client =
                new SigV4HttpClient(
                        "us-east-1",
                        StaticCredentialsProvider.create(
                                AwsSessionCredentials.create("AKIAFAKE", "secretFake", "sessionTokenFake")));

        client.post(server.url("/embed").uri(), "lambda", "{\"question\":\"exact body\"}");

        RecordedRequest recorded = server.takeRequest();
        assertThat(recorded.getBody().readUtf8()).isEqualTo("{\"question\":\"exact body\"}");
    }
}
