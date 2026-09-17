package com.cead.meeting.infrastructure.opensearch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
    void bulkIndexMetadataNeverSpecifiesACustomIdVectorSearchCollectionsRejectIt() throws InterruptedException {
        // Real, live-confirmed bug (Stage 3, 2026-09-16): every bulk item that specified its own
        // _id was rejected by this VECTORSEARCH collection with a 400 illegal_argument_exception
        // ("Document ID is not supported in create/index operation request") - masked for as long
        // as it was because the bulk response's per-item errors were never inspected, so every
        // prior "successful" 200 actually stored nothing (confirmed via AOSS's own
        // SearchableDocuments/StorageUsedInS3 CloudWatch metrics staying at exactly 0).
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{\"errors\":false,\"items\":[]}"));
        OpenSearchServerlessVectorIndexRepository repository = repository();

        repository.index(List.of(chunk()));

        server.takeRequest();
        RecordedRequest bulkRequest = server.takeRequest();
        String actionLine = bulkRequest.getBody().readUtf8().split("\n")[0];
        assertThat(actionLine).doesNotContain("\"_id\"");
        assertThat(actionLine).contains("\"_index\":\"meeting-chunks\"");
    }

    @Test
    void bulkIndexSourcePersistsChunkIdAsANormalFieldNotAsOpenSearchsDocumentId() throws InterruptedException {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{\"errors\":false,\"items\":[]}"));
        OpenSearchServerlessVectorIndexRepository repository = repository();

        repository.index(List.of(chunk()));

        server.takeRequest();
        RecordedRequest bulkRequest = server.takeRequest();
        String sourceLine = bulkRequest.getBody().readUtf8().split("\n")[1];
        assertThat(sourceLine).contains("\"chunkId\":\"chunk-1\"");
    }

    @Test
    void searchNestsTheTenantFilterInsideTheKnnClauseNotAsASiblingBoolFilter() throws InterruptedException {
        // Real, live-confirmed bug (Stage 3 §6, 2026-09-16): a sibling bool.must[knn]+bool.filter
        // query - the shape a managed OpenSearch cluster accepts as an ordinary post-filter - got a
        // 200 with hits.total.value=0 on every real AOSS query against a real, correctly-indexed,
        // non-empty index. AWS's own doc (serverless-vector-search.html, "Filtered search") shows
        // only one working shape: the filter nested inside the knn clause itself. Never caught
        // earlier because ask() was never live-tested until now (only ingestion was, this window).
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{\"hits\":{\"hits\":[]}}"));
        OpenSearchServerlessVectorIndexRepository repository =
                new OpenSearchServerlessVectorIndexRepository(
                        server.url("/").toString(),
                        "meeting-chunks",
                        "us-east-1",
                        StaticCredentialsProvider.create(AwsSessionCredentials.create("AKIAFAKE", "secretFake", "sessionTokenFake")));

        repository.search("user-a", new float[] {0.1f, 0.2f}, 5);

        RecordedRequest searchRequest = server.takeRequest();
        String body = searchRequest.getBody().readUtf8();
        assertThat(body).contains("\"knn\":{\"embedding\":{\"vector\":[0.1,0.2],\"k\":5,\"filter\":{\"term\":{\"userId\":\"user-a\"}}}}");
        assertThat(body).doesNotContain("\"bool\"");
    }

    @Test
    void indexSucceedsWhenTheBulkResponseReportsErrorsFalse() {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{\"errors\":false,\"items\":[]}"));
        OpenSearchServerlessVectorIndexRepository repository = repository();

        assertThatCode(() -> repository.index(List.of(chunk())))
                .as("errors:false must not be treated as a failure")
                .doesNotThrowAnyException();
    }

    @Test
    void indexFailsWhenTheBulkResponseReportsAPerItemValidationError() {
        // Real, live-confirmed bug (Stage 3 §7, 2026-09-16): a 200 from /_bulk only means
        // OpenSearch accepted the REQUEST, not that every document inside it was actually
        // indexed - AOSS counted two such 200s as successful IngestionRequestSuccess events
        // while its own StorageUsedInS3/SearchableDocuments metrics stayed at exactly 0 for
        // over an hour, because this method never inspected the bulk response body's "errors"
        // flag or per-item results. A document must never be marked READY off a 200 alone.
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        server.enqueue(
                new MockResponse()
                        .setResponseCode(200)
                        .setBody(
                                "{\"errors\":true,\"items\":[{\"index\":{\"_index\":\"meeting-chunks\",\"_id\":\"chunk-1\","
                                        + "\"status\":400,\"error\":{\"type\":\"illegal_argument_exception\","
                                        + "\"reason\":\"some validation reason\"}}}]}"));
        OpenSearchServerlessVectorIndexRepository repository = repository();

        assertThatThrownBy(() -> repository.index(List.of(chunk())))
                .isInstanceOf(OpenSearchServerlessVectorIndexRepository.OpenSearchException.class)
                .hasMessageContaining("id=chunk-1")
                .hasMessageContaining("status=400")
                .hasMessageContaining("type=illegal_argument_exception")
                .hasMessageContaining("reason=some validation reason");
    }

    @Test
    void indexFailsWhenTheBulkResponseReportsAMappingError() {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        server.enqueue(
                new MockResponse()
                        .setResponseCode(200)
                        .setBody(
                                "{\"errors\":true,\"items\":[{\"index\":{\"_index\":\"meeting-chunks\",\"_id\":\"chunk-1\","
                                        + "\"status\":400,\"error\":{\"type\":\"mapper_parsing_exception\","
                                        + "\"reason\":\"failed to parse field [embedding] of type [knn_vector]\"}}}]}"));
        OpenSearchServerlessVectorIndexRepository repository = repository();

        assertThatThrownBy(() -> repository.index(List.of(chunk())))
                .isInstanceOf(OpenSearchServerlessVectorIndexRepository.OpenSearchException.class)
                .hasMessageContaining("type=mapper_parsing_exception")
                .hasMessageContaining("reason=failed to parse field [embedding] of type [knn_vector]");
    }

    @Test
    void indexFailsWhenTheBulkHttpStatusItselfIsNonTwoHundred() {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        server.enqueue(new MockResponse().setResponseCode(403).setBody("{\"message\":\"Forbidden\"}"));
        OpenSearchServerlessVectorIndexRepository repository = repository();

        assertThatThrownBy(() -> repository.index(List.of(chunk())))
                .isInstanceOf(OpenSearchServerlessVectorIndexRepository.OpenSearchException.class)
                .hasMessageContaining("403");
    }

    @Test
    void deleteByDocumentSearchesForMatchingChunksThenBulkDeletesTheirRealOpenSearchIds() throws InterruptedException {
        // Real, live-confirmed limitation (Stage 3 §7, 2026-09-16): OpenSearch Serverless does
        // not support _delete_by_query at all - every call returned a 404 with an empty body,
        // and it's absent from AWS's own "Supported OpenSearch API operations" reference. The
        // only supported deletion path is DELETE/bulk-delete by _id, so this must search first.
        server.enqueue(
                new MockResponse()
                        .setResponseCode(200)
                        .setBody("{\"hits\":{\"hits\":[{\"_id\":\"os-id-1\"},{\"_id\":\"os-id-2\"}]}}"));
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{\"errors\":false,\"items\":[]}"));
        OpenSearchServerlessVectorIndexRepository repository = repository();

        repository.deleteByDocument("user-a", "doc-a");

        RecordedRequest searchRequest = server.takeRequest();
        String searchBody = searchRequest.getBody().readUtf8();
        assertThat(searchRequest.getPath()).isEqualTo("/meeting-chunks/_search");
        assertThat(searchBody).contains("\"term\":{\"userId\":\"user-a\"}").contains("\"term\":{\"documentId\":\"doc-a\"}");

        RecordedRequest bulkRequest = server.takeRequest();
        assertThat(bulkRequest.getPath()).isEqualTo("/meeting-chunks/_bulk");
        String bulkBody = bulkRequest.getBody().readUtf8();
        assertThat(bulkBody).contains("\"delete\":{\"_index\":\"meeting-chunks\",\"_id\":\"os-id-1\"}");
        assertThat(bulkBody).contains("\"delete\":{\"_index\":\"meeting-chunks\",\"_id\":\"os-id-2\"}");
    }

    @Test
    void deleteByDocumentDeletesNothingAndSkipsTheBulkCallWhenNoChunksMatchCrossTenantSafe() throws InterruptedException {
        // Cross-tenant safety: a wrong/foreign userId simply finds zero chunks (the mandatory
        // userId+documentId filter on the lookup itself), so nothing is deleted and no bulk
        // request is even sent - never falls back to matching on documentId alone.
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{\"hits\":{\"hits\":[]}}"));
        OpenSearchServerlessVectorIndexRepository repository = repository();

        assertThatCode(() -> repository.deleteByDocument("someone-elses-user-id", "doc-a")).doesNotThrowAnyException();

        assertThat(server.getRequestCount()).isEqualTo(1);
    }

    @Test
    void deleteByDocumentSucceedsWhenTheBulkDeleteResponseReportsErrorsFalse() {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{\"hits\":{\"hits\":[{\"_id\":\"os-id-1\"}]}}"));
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{\"errors\":false,\"items\":[]}"));
        OpenSearchServerlessVectorIndexRepository repository = repository();

        assertThatCode(() -> repository.deleteByDocument("user-a", "doc-a")).doesNotThrowAnyException();
    }

    @Test
    void deleteByDocumentFailsWhenTheBulkDeleteResponseReportsErrorsTrue() {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{\"hits\":{\"hits\":[{\"_id\":\"os-id-1\"}]}}"));
        server.enqueue(
                new MockResponse()
                        .setResponseCode(200)
                        .setBody(
                                "{\"errors\":true,\"items\":[{\"delete\":{\"_index\":\"meeting-chunks\",\"_id\":\"os-id-1\","
                                        + "\"status\":404,\"error\":{\"type\":\"not_found_exception\",\"reason\":\"already gone\"}}}]}"));
        OpenSearchServerlessVectorIndexRepository repository = repository();

        assertThatThrownBy(() -> repository.deleteByDocument("user-a", "doc-a"))
                .isInstanceOf(OpenSearchServerlessVectorIndexRepository.OpenSearchException.class)
                .hasMessageContaining("id=os-id-1")
                .hasMessageContaining("type=not_found_exception");
    }

    @Test
    void deleteByDocumentFailsSafelyWithoutDeletingAnythingWhenTheChunkLookupSearchItselfFails() {
        server.enqueue(new MockResponse().setResponseCode(500).setBody("{\"message\":\"internal error\"}"));
        OpenSearchServerlessVectorIndexRepository repository = repository();

        assertThatThrownBy(() -> repository.deleteByDocument("user-a", "doc-a"))
                .isInstanceOf(OpenSearchServerlessVectorIndexRepository.OpenSearchException.class)
                .hasMessageContaining("500");
        // Only the failed search request was sent - no bulk delete call was ever attempted off a
        // failed/unknown chunk lookup.
        assertThat(server.getRequestCount()).isEqualTo(1);
    }

    private OpenSearchServerlessVectorIndexRepository repository() {
        return new OpenSearchServerlessVectorIndexRepository(
                server.url("/").toString(),
                "meeting-chunks",
                "us-east-1",
                StaticCredentialsProvider.create(AwsSessionCredentials.create("AKIAFAKE", "secretFake", "sessionTokenFake")));
    }

    private static IndexedChunk chunk() {
        return new IndexedChunk(
                "chunk-1", "user-a", "doc-a", 0, "text", new float[] {0.1f}, "a.txt", Instant.parse("2026-01-01T00:00:00Z"));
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
