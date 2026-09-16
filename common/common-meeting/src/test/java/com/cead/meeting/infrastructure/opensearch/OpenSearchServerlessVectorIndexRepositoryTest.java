package com.cead.meeting.infrastructure.opensearch;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.meeting.domain.chunk.IndexedChunk;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsSessionCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;

/**
 * Regression test for a real, live-confirmed bug (Stage 3 E2E, 2026-09-16): index() bulk-indexed
 * chunks by posting to the generic /_bulk endpoint (index name only inside the NDJSON body), which
 * OpenSearch Serverless's access policy engine could not attribute to a specific index resource -
 * every real ingestion attempt failed with "Bulk index failed with 403: Forbidden" even though the
 * calling principal's data access policy already grants aoss:WriteDocument on that exact index.
 * Fixed by posting to the index-scoped /{index}/_bulk endpoint instead. Never caught earlier
 * because this class had no test at all.
 */
class OpenSearchServerlessVectorIndexRepositoryTest {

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
    void bulkIndexingPostsToTheIndexScopedBulkEndpointNotTheGenericOne() throws InterruptedException {
        // ensureIndexExists()'s PUT /{index}
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        // the actual bulk index call
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{\"errors\":false,\"items\":[]}"));
        OpenSearchServerlessVectorIndexRepository repository =
                new OpenSearchServerlessVectorIndexRepository(
                        server.url("/").toString(),
                        "meeting-chunks",
                        "us-east-1",
                        StaticCredentialsProvider.create(AwsSessionCredentials.create("AKIAFAKE", "secretFake", "sessionTokenFake")));

        repository.index(
                List.of(
                        new IndexedChunk(
                                "chunk-1", "user-a", "doc-a", 0, "text", new float[] {0.1f}, "a.txt", Instant.parse("2026-01-01T00:00:00Z"))));

        RecordedRequest ensureIndexRequest = server.takeRequest();
        RecordedRequest bulkRequest = server.takeRequest();
        assertThat(bulkRequest.getPath()).isEqualTo("/meeting-chunks/_bulk");
        assertThat(bulkRequest.getBody().readUtf8()).contains("\"_index\":\"meeting-chunks\"");
        assertThat(ensureIndexRequest).isNotNull();
    }

    @Test
    void ensureIndexExistsSendsAGenuinePutNotAPostOpenSearchHasNoPostRouteForIndexCreation() throws InterruptedException {
        // OpenSearch's index-creation API (PUT /{index}) genuinely requires PUT: using POST here
        // previously 404'd silently (only logged as a WARN, never thrown), so the index was never
        // actually created and every subsequent write into it was rejected with 403 - one root
        // cause masquerading as two different-looking failures at two different call sites.
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{\"errors\":false,\"items\":[]}"));
        OpenSearchServerlessVectorIndexRepository repository =
                new OpenSearchServerlessVectorIndexRepository(
                        server.url("/").toString(),
                        "meeting-chunks",
                        "us-east-1",
                        StaticCredentialsProvider.create(AwsSessionCredentials.create("AKIAFAKE", "secretFake", "sessionTokenFake")));

        repository.index(
                List.of(
                        new IndexedChunk(
                                "chunk-1", "user-a", "doc-a", 0, "text", new float[] {0.1f}, "a.txt", Instant.parse("2026-01-01T00:00:00Z"))));

        RecordedRequest ensureIndexRequest = server.takeRequest();
        assertThat(ensureIndexRequest.getMethod()).isEqualTo("PUT");
        assertThat(ensureIndexRequest.getPath()).isEqualTo("/meeting-chunks");
    }
}
