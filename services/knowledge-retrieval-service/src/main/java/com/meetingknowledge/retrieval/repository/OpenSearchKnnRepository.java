package com.meetingknowledge.retrieval.repository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.meetingknowledge.common.model.KnowledgeChunk;
import com.meetingknowledge.retrieval.model.SearchQuery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reproduces the exact retrieval mechanism verified against the real la-macchina source
 * (docs/current-rag-discovery.md): pure knn query, k from configuration, no score threshold,
 * no filters. Same self-signed-cert handling as la-macchinna's restore.py (local single-node
 * dev cert, not for production use as-is).
 */
@Component
public class OpenSearchKnnRepository implements OpenSearchRepository {

    private static final Logger log = LoggerFactory.getLogger(OpenSearchKnnRepository.class);

    private final String openSearchUrl;
    private final String index;
    private final String authHeader;
    private final SSLContext sslContext;
    private final ObjectMapper objectMapper;

    public OpenSearchKnnRepository(
            @Value("${mka.opensearch.url}") String openSearchUrl,
            @Value("${mka.opensearch.index}") String index,
            @Value("${mka.opensearch.username}") String username,
            @Value("${mka.opensearch.password}") String password,
            ObjectMapper objectMapper) {
        this.openSearchUrl = openSearchUrl;
        this.index = index;
        this.authHeader = "Basic " + Base64.getEncoder()
                .encodeToString((username + ":" + password).getBytes());
        this.objectMapper = objectMapper;
        this.sslContext = trustAllSslContext();
    }

    @Override
    public List<KnowledgeChunk> semanticSearch(SearchQuery query) {
        long start = System.nanoTime();
        log.info("stage=opensearch_start");
        try {
            // Fresh client per call, not a shared pooled one - see HttpQueryEmbeddingProvider
            // for why a reused java.net.http connection pool is unreliable against a local dev
            // server here; one call per question makes this negligible overhead.
            HttpClient httpClient = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(5))
                    .sslContext(sslContext)
                    .build();

            String body = buildKnnQuery(query.queryVector(), query.topK());
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(openSearchUrl + "/" + index + "/_search"))
                    .header("Content-Type", "application/json")
                    .header("Authorization", authHeader)
                    .timeout(Duration.ofSeconds(10))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new OpenSearchException(
                        "OpenSearch returned " + response.statusCode() + ": " + response.body());
            }

            List<KnowledgeChunk> chunks = parseHits(response.body());
            log.info("stage=opensearch_end elapsed_ms={}", (System.nanoTime() - start) / 1_000_000);
            return chunks;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new OpenSearchException("Failed to reach OpenSearch at " + openSearchUrl, e);
        }
    }

    private String buildKnnQuery(float[] vector, int k) throws IOException {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("size", k);

        ObjectNode vectorNode = objectMapper.createObjectNode();
        var vectorArray = objectMapper.createArrayNode();
        for (float v : vector) {
            vectorArray.add(v);
        }
        vectorNode.set("vector", vectorArray);
        vectorNode.put("k", k);

        ObjectNode embeddingNode = objectMapper.createObjectNode();
        embeddingNode.set("embedding", vectorNode);

        ObjectNode knnNode = objectMapper.createObjectNode();
        knnNode.set("knn", embeddingNode);

        root.set("query", knnNode);
        return objectMapper.writeValueAsString(root);
    }

    private List<KnowledgeChunk> parseHits(String responseBody) throws IOException {
        JsonNode hits = objectMapper.readTree(responseBody).path("hits").path("hits");
        List<KnowledgeChunk> chunks = new ArrayList<>();
        for (JsonNode hit : hits) {
            JsonNode source = hit.path("_source");
            Map<String, Object> metadata = new HashMap<>();
            metadata.put("section_title", source.path("section_title").asText(null));
            metadata.put("section_path", source.path("section_path").asText(null));
            metadata.put("chunk_index", source.path("chunk_index").asInt());
            metadata.put("page_range", source.path("page_range"));
            metadata.put("word_count", source.path("word_count").asInt());
            metadata.put("parent_section", source.path("parent_section").asText(null));
            metadata.put("prev_chunk_id", source.path("prev_chunk_id").asText(null));
            metadata.put("next_chunk_id", source.path("next_chunk_id").asText(null));

            chunks.add(new KnowledgeChunk(
                    hit.path("_id").asText(),
                    source.path("text").asText(""),
                    hit.path("_score").asDouble(),
                    source.path("source_category").asText(null),
                    source.path("source_file").asText(null),
                    metadata
            ));
        }
        return chunks;
    }

    /** Local single-node dev cert, same trust posture as la-macchinna's restore.py. */
    private static SSLContext trustAllSslContext() {
        try {
            SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, new TrustManager[]{new X509TrustManager() {
                public void checkClientTrusted(X509Certificate[] chain, String authType) {
                }

                public void checkServerTrusted(X509Certificate[] chain, String authType) {
                }

                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }}, new java.security.SecureRandom());
            return sslContext;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to build trust-all SSLContext", e);
        }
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
