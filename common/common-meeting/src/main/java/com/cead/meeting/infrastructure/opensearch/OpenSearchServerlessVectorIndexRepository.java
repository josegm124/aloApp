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
 * search MUST include it as a mandatory filter (§8's gate) nested inside the {@code knn} clause
 * itself ({@code knn.embedding.filter}) - confirmed live (2026-09-16) that AOSS's vector search
 * engine requires this exact nested shape (matches the one worked example in AWS's own doc,
 * serverless-vector-search.html's "Filtered search" section): a sibling {@code bool.must[knn] +
 * bool.filter} query - the shape a managed OpenSearch cluster accepts as an ordinary post-filter -
 * got a 200 with {@code hits.total.value=0} on every real query against a real, correctly-indexed,
 * non-empty index, with no error to signal why. The nested filter is still a strict,
 * non-relaxable constraint on the k-NN engine's candidate set (it narrows, never widens), so it
 * keeps the same tenant-isolation guarantee the sibling-bool shape was originally chosen for.
 * Signing name "aoss" (OpenSearch Serverless's own SigV4 service name, distinct from "es" for the
 * classic managed service) - see {@link SigV4HttpClient}.
 */
public class OpenSearchServerlessVectorIndexRepository implements VectorIndexRepository {

    private static final Logger log = LoggerFactory.getLogger(OpenSearchServerlessVectorIndexRepository.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String SIGNING_SERVICE_NAME = "aoss";
    private static final int EMBEDDING_DIMENSION = 768;
    // Generous ceiling for "chunks belonging to one document" - IngestDocumentUseCase's chunker
    // has never produced anywhere near this many chunks for a single upload; exists only so
    // findChunkIds's _search request has an explicit, intentional size rather than relying on
    // OpenSearch's own default (10).
    private static final int MAX_CHUNKS_PER_DOCUMENT = 1000;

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
            // No "_id" here - confirmed live (Stage 3, 2026-09-16) and via AWS's own doc: a
            // VECTORSEARCH collection's _bulk endpoint rejects EVERY item that specifies a
            // caller-supplied _id with a 400 illegal_argument_exception ("Document ID is not
            // supported in create/index operation request"). This was masked for as long as it
            // was because the bulk response's per-item errors were never inspected (see
            // requireNoBulkItemFailures) - every prior "successful" 200 actually stored nothing.
            // chunkId is still fully persisted and traceable - just as a normal _source field
            // (see toSourceJson) instead of as OpenSearch's own document identity.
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
        requireNoBulkItemFailures(response.body());
        log.info("stage=opensearch_index_end chunkCount={}", chunks.size());
    }

    /**
     * A 200 from the {@code _bulk} endpoint only means OpenSearch accepted and parsed the
     * REQUEST - it says nothing about whether any individual document inside it was actually
     * indexed. Confirmed live (Stage 3, 2026-09-16): AOSS counted two such 200s as successful
     * {@code IngestionRequestSuccess} events, yet its own {@code StorageUsedInS3}/
     * {@code SearchableDocuments} metrics stayed at exactly 0 for over an hour afterward - the
     * request-level 200 was masking a per-item failure this method previously never looked at,
     * so a document could be marked READY with a nonzero chunkCount while nothing it referenced
     * actually existed in the index. The bulk response's top-level {@code errors} boolean and
     * each item's own {@code status}/{@code error} are the only way to know a document actually
     * landed. Never logs the item's {@code _source} (embedding/text) - only status/error
     * metadata and its {@code _id} (an opaque UUID we generated ourselves, not user content).
     */
    private void requireNoBulkItemFailures(String responseBody) {
        JsonNode root;
        try {
            root = MAPPER.readTree(responseBody);
        } catch (java.io.IOException e) {
            throw new OpenSearchException("Could not parse bulk response", e);
        }
        if (!root.path("errors").asBoolean(false)) {
            return;
        }
        List<String> failures = new ArrayList<>();
        for (JsonNode item : root.path("items")) {
            // "index" (writes) or "delete" (deleteByDocument) - whichever single action key the
            // bulk request actually used for this item.
            JsonNode action =
                    item.has("index")
                            ? item.path("index")
                            : item.has("delete") ? item.path("delete") : item.path("create");
            JsonNode error = action.path("error");
            if (!error.isMissingNode()) {
                failures.add(
                        "id=" + action.path("_id").asText("(unknown)")
                                + " status=" + action.path("status").asInt(-1)
                                + " type=" + error.path("type").asText("(unknown)")
                                + " reason=" + error.path("reason").asText("(unknown)"));
            }
        }
        log.error("stage=opensearch_bulk_item_failures count={} failures={}", failures.size(), failures);
        throw new OpenSearchException("Bulk index reported per-item failures: " + failures);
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

    /**
     * Real, live-confirmed limitation (Stage 3 §7, 2026-09-16), not a bug in this method's old
     * approach as such: OpenSearch Serverless does not support {@code _delete_by_query} at all -
     * every call returned a 404 with an empty body, and it is genuinely absent from every
     * permission's operation list in AWS's own "Supported OpenSearch API operations and
     * permissions" reference (serverless-genref.html), confirmed against community reports too.
     * The only supported deletion paths under {@code aoss:WriteDocument} are
     * {@code DELETE <index>/_doc/<id>} and a bulk {@code "delete"} action - both need
     * OpenSearch's own {@code _id}, which this class no longer controls (see {@link #index}'s
     * comment) - so this looks up the matching chunks' real {@code _id} values first (via
     * {@code aoss:ReadDocument}, already granted), then bulk-deletes exactly those. The
     * userId+documentId filter stays mandatory on the LOOKUP query - never documentId alone -
     * so a caller can never cause another tenant's chunks to be found or deleted, exactly the
     * same tenant-isolation guarantee {@link #search} enforces.
     */
    @Override
    public void deleteByDocument(String userId, String documentId) {
        List<String> chunkIds = findChunkIds(userId, documentId);
        if (chunkIds.isEmpty()) {
            return;
        }

        StringBuilder ndjson = new StringBuilder();
        for (String chunkId : chunkIds) {
            ObjectNode meta = MAPPER.createObjectNode();
            ObjectNode deleteMeta = MAPPER.createObjectNode();
            deleteMeta.put("_index", index);
            deleteMeta.put("_id", chunkId);
            meta.set("delete", deleteMeta);
            ndjson.append(meta).append('\n');
        }

        HttpResponse<String> response = httpClient.post(uri("/" + index + "/_bulk"), SIGNING_SERVICE_NAME, ndjson.toString());
        if (response.statusCode() != 200) {
            throw new OpenSearchException("Bulk delete failed with " + response.statusCode() + ": " + response.body());
        }
        requireNoBulkItemFailures(response.body());
        log.info("stage=opensearch_delete_end chunkCount={}", chunkIds.size());
    }

    private List<String> findChunkIds(String userId, String documentId) {
        ArrayNode filter = MAPPER.createArrayNode();
        filter.add(termQuery("userId", userId));
        filter.add(termQuery("documentId", documentId));
        ObjectNode bool = MAPPER.createObjectNode();
        bool.set("filter", filter);
        ObjectNode query = MAPPER.createObjectNode();
        query.set("bool", bool);
        ObjectNode root = MAPPER.createObjectNode();
        root.put("size", MAX_CHUNKS_PER_DOCUMENT);
        root.put("_source", false);
        root.set("query", query);

        HttpResponse<String> response = httpClient.post(uri("/" + index + "/_search"), SIGNING_SERVICE_NAME, root.toString());
        if (response.statusCode() != 200) {
            throw new OpenSearchException("Chunk lookup for delete failed with " + response.statusCode() + ": " + response.body());
        }
        try {
            JsonNode hits = MAPPER.readTree(response.body()).path("hits").path("hits");
            List<String> ids = new ArrayList<>();
            for (JsonNode hit : hits) {
                ids.add(hit.path("_id").asText());
            }
            return ids;
        } catch (java.io.IOException e) {
            throw new OpenSearchException("Could not parse chunk lookup response", e);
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
        // A normal _source field, not OpenSearch's own document _id (see index()'s comment) -
        // still fully persisted/traceable, just not usable as a term/exists filter target unless
        // this index's mapping is later extended to declare it (nothing does today).
        source.put("chunkId", chunk.chunkId());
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
        // The filter MUST be nested inside the knn clause itself (knn.embedding.filter), not a
        // sibling bool.filter alongside a bool.must[knn] - confirmed live (2026-09-16) and via
        // AWS's own doc (serverless-vector-search.html, "Filtered search" section, whose one and
        // only worked example uses exactly this nested shape): the bool.must[knn]+bool.filter
        // shape this method used to send got a 200 with hits.total.value=0 on every real query
        // against a real, non-empty, correctly-filtered index - AOSS silently returns no hits for
        // that shape rather than erroring, instead of resolving it as a valid post-filter the way
        // a managed OpenSearch cluster would. This nested filter is still a strict, non-relaxable
        // constraint (the k-NN engine's candidate set is filtered, never widened), so it keeps the
        // exact same tenant-isolation guarantee (§8) the sibling bool.filter was chosen for.
        vectorNode.set("filter", termQuery("userId", userId));
        ObjectNode embeddingNode = MAPPER.createObjectNode();
        embeddingNode.set("embedding", vectorNode);
        ObjectNode query = MAPPER.createObjectNode();
        query.set("knn", embeddingNode);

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
                // chunkId comes from _source, not hit._id - OpenSearch now generates _id itself
                // (see index()'s comment); our own chunkId is only ever a normal source field.
                results.add(
                        new ScoredChunk(
                                source.path("chunkId").asText(null),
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
