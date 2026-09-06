package com.meetingknowledge.retrieval.embedding;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Calls the embedding-service sidecar (Python/FastAPI + sentence-transformers). The service
 * itself applies the "query: " prefix and encodes with intfloat/multilingual-e5-base — this
 * class only sends the raw question and does not duplicate that logic (single source of truth
 * for the embedding mechanism, see docs/current-rag-discovery.md).
 */
@Component
public class HttpQueryEmbeddingProvider implements QueryEmbeddingProvider {

    private static final Logger log = LoggerFactory.getLogger(HttpQueryEmbeddingProvider.class);

    private final String embeddingServiceUrl;
    private final ObjectMapper objectMapper;

    public HttpQueryEmbeddingProvider(
            @Value("${mka.embedding.service-url}") String embeddingServiceUrl,
            ObjectMapper objectMapper) {
        this.embeddingServiceUrl = embeddingServiceUrl;
        this.objectMapper = objectMapper;
    }

    @Override
    public float[] embed(String question) {
        long start = System.nanoTime();
        log.info("stage=embedding_start");
        try {
            // A fresh client per call, not a shared pooled one: uvicorn drops reused HTTP/1.1
            // keep-alive connections from java.net.http's connection pool (EOFException on the
            // second call onward) - one call per question makes a new connection negligible.
            HttpClient httpClient = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

            String body = objectMapper.writeValueAsString(new EmbedRequest(question));
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(embeddingServiceUrl + "/embed"))
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(30))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new EmbeddingServiceException(
                        "embedding-service returned " + response.statusCode() + ": " + response.body());
            }

            JsonNode root = objectMapper.readTree(response.body());
            JsonNode vectorNode = root.get("vector");
            float[] vector = new float[vectorNode.size()];
            for (int i = 0; i < vector.length; i++) {
                vector[i] = (float) vectorNode.get(i).asDouble();
            }
            log.info("stage=embedding_end elapsed_ms={}", (System.nanoTime() - start) / 1_000_000);
            return vector;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new EmbeddingServiceException("Failed to reach embedding-service at " + embeddingServiceUrl, e);
        }
    }

    private record EmbedRequest(String question) {
    }

    public static class EmbeddingServiceException extends RuntimeException {
        public EmbeddingServiceException(String message) {
            super(message);
        }

        public EmbeddingServiceException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
