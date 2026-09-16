package com.cead.meeting.infrastructure.opensearch;

import com.cead.meeting.application.port.VectorIndexRepository;
import com.cead.meeting.domain.chunk.IndexedChunk;
import com.cead.meeting.domain.chunk.ScoredChunk;
import com.cead.meeting.infrastructure.aws.SigV4HttpClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;

/**
 * Real Amazon OpenSearch Serverless (VECTORSEARCH collection) client for the shared-collection,
 * tenant-filtered design (§5): one index, every document/chunk carries {@code userId}, and every
 * search MUST include it as a mandatory {@code bool}/{@code filter} clause (§8's gate) - not the
 * k-NN plugin's own "efficient filter" sub-clause, deliberately: a {@code bool.filter} strictly
 * excludes non-matching hits from the response regardless of how the k-NN engine internally
 * selects its candidate set, which is the property that actually matters for tenant isolation.
 * Signing name "aoss" (OpenSearch Serverless's own SigV4 service name, distinct from "es" for the
 * classic managed service) - see {@link SigV4HttpClient}.
 *
 * <p>Same knn query shape knowledge-retrieval-service's local-dev-only OpenSearchKnnRepository
 * already verified against the real index (docs/knowledge/current-rag-discovery.md) - this reuses
 * the mechanism, not a redesign, over a different (signed, serverless) transport.
 */
public class OpenSearchServerlessVectorIndexRepository implements VectorIndexRepository {

    private static final Logger log = LoggerFactory.getLogger(OpenSearchServerlessVectorIndexRepository.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String SIGNING_SERVICE_NAME = "aoss";
    private static final int EMBEDDING_DIMENSION = 768;

    private final URI collectionEndpoint;
    private final String index;
    private final SigV4HttpClient httpClient;
    private final AtomicBoolean indexEnsured = new AtomicBoolean(false);

    public OpenSearchServerlessVectorIndexRepository(String collectionEndpoint, String index, String region) {
        this(collectionEndpoint, index, region, DefaultCredentialsProvider.create());
    }

    OpenSearchServerlessVectorIndexRepository(
            String collectionEndpoint, String index, String region, AwsCredentialsProvider credentialsProvider) {
        this.collectionEndpoint = URI.create(trimTrailingSlash(collectionEndpoint));
        this.index = index;
        this.httpClient = new SigV4HttpClient(region, credentialsProvider);
    }

    @Override
    public void index(List<IndexedChunk> chunks) {
        if (chunks.isEmpty()) {
            return;
        }
        ensureIndexExists();

        StringBuilder ndjson = new StringBuilder();
        for (IndexedChunk chunk : chunks) {
            ObjectNode meta = MAPPER.createObjectNode();
            ObjectNode indexMeta = MAPPER.createObjectNode();
            indexMeta.put("_index", index);
            indexMeta.put("_id", chunk.chunkId());
            meta.set("index", indexMeta);
            ndjson.append(meta).append('\n').append(toSourceJson(chunk)).append('\n');
        }

        // The index-scoped bulk endpoint (/{index}/_bulk), not the generic /_bulk - confirmed live:
        // OpenSearch Serverless's access policy resource matching is path-based (index/aloapp-
        // meeting/*), and rejected the generic /_bulk endpoint with a blanket 403 even though the
        // exact same principal's data access policy already grants aoss:WriteDocument on that index
        // - it could not attribute the write to a specific index resource from the NDJSON body
        // alone. _index is still included per action below (harmless/redundant on this endpoint,
        // and keeps the NDJSON shape unchanged if a future caller ever needs mixed-index bulk).
        HttpResponse<String> response = httpClient.post(uri("/" + index + "/_bulk"), SIGNING_SERVICE_NAME, ndjson.toString());
        if (response.statusCode() != 200) {
            throw new OpenSearchException("Bulk index failed with " + response.statusCode() + ": " + response.body());
        }
        log.info("stage=opensearch_index_end chunkCount={}", chunks.size());
    }

    @Override
    public List<ScoredChunk> search(String userId, float[] queryVector, int topK) {
        if (userId == null || userId.isBlank()) {
            // Never search without a tenant filter - a blank userId would otherwise silently
            // become "no filter" in OpenSearch's query DSL, not a validation error.
            throw new IllegalArgumentException("userId is required for a tenant-scoped search");
        }

        String body = buildFilteredKnnQuery(userId, queryVector, topK);
        HttpResponse<String> response = httpClient.post(uri("/" + index + "/_search"), SIGNING_SERVICE_NAME, body);
        if (response.statusCode() != 200) {
            throw new OpenSearchException("Search failed with " + response.statusCode() + ": " + response.body());
        }
        return parseHits(response.body());
    }

    @Override
    public void deleteByDocument(String userId, String documentId) {
        ObjectNode root = MAPPER.createObjectNode();
        ObjectNode bool = MAPPER.createObjectNode();
        ArrayNode filter = MAPPER.createArrayNode();
        filter.add(termQuery("userId", userId));
        filter.add(termQuery("documentId", documentId));
        bool.set("filter", filter);
        ObjectNode query = MAPPER.createObjectNode();
        query.set("bool", bool);
        root.set("query", query);

        HttpResponse<String> response = httpClient.post(uri("/" + index + "/_delete_by_query"), SIGNING_SERVICE_NAME, root.toString());
        if (response.statusCode() != 200) {
            throw new OpenSearchException("Delete by document failed with " + response.statusCode() + ": " + response.body());
        }
    }

    /**
     * OpenSearch Serverless has no CDK L2 construct for index/mapping creation (it's a data-plane
     * operation, not CloudFormation-manageable) - created lazily and idempotently on first use
     * instead of via a deploy-time custom resource, which also makes this work unchanged against
     * a local/test OpenSearch instance.
     */
    private void ensureIndexExists() {
        if (!indexEnsured.compareAndSet(false, true)) {
            return;
        }
        ObjectNode mappings = MAPPER.createObjectNode();
        ObjectNode properties = MAPPER.createObjectNode();
        properties.set("userId", MAPPER.createObjectNode().put("type", "keyword"));
        properties.set("documentId", MAPPER.createObjectNode().put("type", "keyword"));
        properties.set("chunkIndex", MAPPER.createObjectNode().put("type", "integer"));
        properties.set("text", MAPPER.createObjectNode().put("type", "text"));
        properties.set("sourceFilename", MAPPER.createObjectNode().put("type", "keyword"));
        properties.set("createdAt", MAPPER.createObjectNode().put("type", "date"));

        ObjectNode embeddingField = MAPPER.createObjectNode();
        embeddingField.put("type", "knn_vector");
        embeddingField.put("dimension", EMBEDDING_DIMENSION);
        ObjectNode method = MAPPER.createObjectNode();
        method.put("engine", "faiss");
        method.put("name", "hnsw");
        method.put("space_type", "cosinesimil");
        embeddingField.set("method", method);
        properties.set("embedding", embeddingField);

        mappings.set("properties", properties);
        ObjectNode root = MAPPER.createObjectNode();
        root.set("mappings", mappings);
        ObjectNode settings = MAPPER.createObjectNode();
        settings.put("index.knn", true);
        root.set("settings", settings);

        // PUT, not post() - index creation is OpenSearch's PUT /{index} API. Using post() here
        // silently 404'd (OpenSearch has no POST route at that path) and, because that failure was
        // only ever logged as a WARN below rather than thrown, the index was never actually
        // created - every subsequent write then failed too. See SigV4HttpClient.put()'s javadoc.
        HttpResponse<String> response = httpClient.put(uri("/" + index), SIGNING_SERVICE_NAME, root.toString());
        // 400 with resource_already_exists_exception is expected on every cold start after the
        // first - PUT isn't naturally idempotent for index creation, and there's no separate
        // "does this index exist" call worth the extra round trip on the common path.
        if (response.statusCode() != 200 && !response.body().contains("resource_already_exists_exception")) {
            log.warn("stage=opensearch_ensure_index_unexpected status={} body={}", response.statusCode(), response.body());
        }
    }

    private static String toSourceJson(IndexedChunk chunk) {
        ObjectNode source = MAPPER.createObjectNode();
        source.put("userId", chunk.userId());
        source.put("documentId", chunk.documentId());
        source.put("chunkIndex", chunk.chunkIndex());
        source.put("text", chunk.text());
        source.put("sourceFilename", chunk.sourceFilename());
        source.put("createdAt", chunk.createdAt().toString());
        ArrayNode vector = MAPPER.createArrayNode();
        for (float v : chunk.embedding()) {
            vector.add(v);
        }
        source.set("embedding", vector);
        return source.toString();
    }

    private static String buildFilteredKnnQuery(String userId, float[] vector, int k) {
        ObjectNode vectorNode = MAPPER.createObjectNode();
        ArrayNode vectorArray = MAPPER.createArrayNode();
        for (float v : vector) {
            vectorArray.add(v);
        }
        vectorNode.set("vector", vectorArray);
        vectorNode.put("k", k);
        ObjectNode embeddingNode = MAPPER.createObjectNode();
        embeddingNode.set("embedding", vectorNode);
        ObjectNode knnNode = MAPPER.createObjectNode();
        knnNode.set("knn", embeddingNode);

        ArrayNode must = MAPPER.createArrayNode();
        must.add(knnNode);
        ArrayNode filter = MAPPER.createArrayNode();
        filter.add(termQuery("userId", userId));

        ObjectNode bool = MAPPER.createObjectNode();
        bool.set("must", must);
        bool.set("filter", filter);
        ObjectNode query = MAPPER.createObjectNode();
        query.set("bool", bool);

        ObjectNode root = MAPPER.createObjectNode();
        root.put("size", k);
        root.set("query", query);
        return root.toString();
    }

    private static ObjectNode termQuery(String field, String value) {
        ObjectNode term = MAPPER.createObjectNode();
        term.put(field, value);
        ObjectNode termNode = MAPPER.createObjectNode();
        termNode.set("term", term);
        return termNode;
    }

    private List<ScoredChunk> parseHits(String responseBody) {
        try {
            JsonNode hits = MAPPER.readTree(responseBody).path("hits").path("hits");
            List<ScoredChunk> results = new ArrayList<>();
            for (JsonNode hit : hits) {
                JsonNode source = hit.path("_source");
                results.add(
                        new ScoredChunk(
                                hit.path("_id").asText(),
                                source.path("documentId").asText(null),
                                source.path("text").asText(""),
                                source.path("sourceFilename").asText(null),
                                hit.path("_score").asDouble()));
            }
            return results;
        } catch (java.io.IOException e) {
            throw new OpenSearchException("Could not parse OpenSearch response", e);
        }
    }

    private URI uri(String path) {
        return URI.create(collectionEndpoint + path);
    }

    private static String trimTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    public static class OpenSearchException extends RuntimeException {
        public OpenSearchException(String message) {
            super(message);
        }

        public OpenSearchException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
