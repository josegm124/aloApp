package com.meetingknowledge.backend.retriever;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.meetingknowledge.backend.engine.KnowledgeRetriever;
import com.meetingknowledge.common.model.KnowledgeChunk;
import com.meetingknowledge.backend.model.RetrievedContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * MCP client (codex plan section 12/26): backend -> MCP client -> search_knowledge -> chunks.
 * The KnowledgeEngine never talks to OpenSearch directly (Gate 4). Calls the MCP's
 * search_knowledge contract exactly as frozen in docs/contracts.md - swapping the temporary REST
 * transport for real MCP Streamable HTTP later should only require changing this class.
 */
@Component
public class McpKnowledgeRetriever implements KnowledgeRetriever {

    private static final Logger log = LoggerFactory.getLogger(McpKnowledgeRetriever.class);

    private final String mcpServerUrl;
    private final ObjectMapper objectMapper;

    public McpKnowledgeRetriever(
            @Value("${mka.mcp.server-url}") String mcpServerUrl,
            ObjectMapper objectMapper) {
        this.mcpServerUrl = mcpServerUrl;
        this.objectMapper = objectMapper;
    }

    @Override
    public RetrievedContext retrieve(String question) {
        // Reuse the request-scoped id from RequestIdFilter (codex plan section 21: propagate Web
        // -> Backend -> MCP) so backend and MCP logs correlate; fall back to a fresh one when
        // called outside an HTTP request (e.g. this class's own unit tests).
        String requestId = MDC.get("requestId");
        if (requestId == null) {
            requestId = UUID.randomUUID().toString();
        }

        long start = System.nanoTime();
        log.info("stage=mcp_start");
        try {
            // Fresh client per call - see mcp-knowledge-server's HttpQueryEmbeddingProvider for
            // why a shared/pooled java.net.http connection is unreliable against some HTTP/1.1
            // servers; one call per question makes this negligible overhead.
            HttpClient httpClient = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

            String body = objectMapper.writeValueAsString(Map.of("question", question));
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(mcpServerUrl + "/tools/search_knowledge"))
                    .header("Content-Type", "application/json")
                    .header("X-Request-Id", requestId)
                    .timeout(Duration.ofSeconds(10))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                throw new McpUnavailableException(
                        "requestId=" + requestId + " MCP returned " + response.statusCode() + ": " + response.body());
            }

            RetrievedContext context = new RetrievedContext(parseChunks(response.body()));
            log.info("stage=mcp_end elapsed_ms={}", (System.nanoTime() - start) / 1_000_000);
            return context;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new McpUnavailableException(
                    "requestId=" + requestId + " failed to reach MCP at " + mcpServerUrl, e);
        }
    }

    private List<KnowledgeChunk> parseChunks(String responseBody) throws IOException {
        JsonNode chunksNode = objectMapper.readTree(responseBody).path("chunks");
        List<KnowledgeChunk> chunks = new ArrayList<>();
        for (JsonNode chunk : chunksNode) {
            Map<String, Object> metadata = new HashMap<>();
            chunk.path("metadata").fields()
                    .forEachRemaining(entry -> metadata.put(entry.getKey(), objectMapper.convertValue(entry.getValue(), Object.class)));

            chunks.add(new KnowledgeChunk(
                    chunk.path("id").asText(),
                    chunk.path("text").asText(""),
                    chunk.path("score").asDouble(),
                    chunk.path("source").asText(null),
                    chunk.path("document").asText(null),
                    metadata
            ));
        }
        return chunks;
    }
}
