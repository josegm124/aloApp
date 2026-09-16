package com.cead.meeting.infrastructure.embedding;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsSessionCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;

/**
 * Regression test for a real, live-confirmed bug (Stage 3 E2E, 2026-09-16): every ingest/ask call
 * reached embedding-service's Function URL (past the IAM/SigV4 layer, itself fixed separately) but
 * got FastAPI's own 404 {"detail":"Not Found"} - the code called the Function URL's bare root, but
 * embedding-service/app/main.py defines its route at POST /embed, not "/". Never caught earlier
 * because this class had no test at all.
 */
class FunctionUrlEmbeddingProviderTest {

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
    void requestsGoToTheEmbedPathNotTheFunctionUrlsBareRoot() throws InterruptedException {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{\"vector\":[0.1,0.2],\"model\":\"e5-base\"}"));
        FunctionUrlEmbeddingProvider provider =
                new FunctionUrlEmbeddingProvider(
                        server.url("/").toString(),
                        "us-east-1",
                        StaticCredentialsProvider.create(AwsSessionCredentials.create("AKIAFAKE", "secretFake", "sessionTokenFake")));

        provider.embedQuery("hello");

        RecordedRequest recorded = server.takeRequest();
        assertThat(recorded.getPath()).isEqualTo("/embed");
    }

    @Test
    void worksTheSameWhenTheConfiguredFunctionUrlHasNoTrailingSlash() throws InterruptedException {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{\"vector\":[0.1],\"model\":\"e5-base\"}"));
        String urlNoTrailingSlash = server.url("/").toString().replaceAll("/$", "");
        FunctionUrlEmbeddingProvider provider =
                new FunctionUrlEmbeddingProvider(
                        urlNoTrailingSlash,
                        "us-east-1",
                        StaticCredentialsProvider.create(AwsSessionCredentials.create("AKIAFAKE", "secretFake", "sessionTokenFake")));

        provider.embedPassage("chunk text");

        RecordedRequest recorded = server.takeRequest();
        assertThat(recorded.getPath()).isEqualTo("/embed");
    }
}
