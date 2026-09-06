package com.meetingknowledge.backend.retriever;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.meetingknowledge.backend.model.RetrievedContext;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * codex plan section 26/Gate 4: a test from Spring obtains chunks through the MCP - no direct
 * OpenSearch access. Uses a real HTTP server (JDK built-in, no new test dependency) standing in
 * for the MCP, so this exercises McpKnowledgeRetriever's actual network/parsing code, not mocks.
 */
class McpKnowledgeRetrieverTest {

    private HttpServer fakeMcp;

    @AfterEach
    void stopServer() {
        if (fakeMcp != null) {
            fakeMcp.stop(0);
        }
    }

    @Test
    void retrievesRealChunksThroughTheMcpContract() throws IOException {
        fakeMcp = startFakeMcp((exchange, requestId) -> {
            String responseBody = """
                    {"chunks":[{"id":"doc.pdf::1","text":"cabecera text","score":0.92,\
                    "source":"proveedor","document":"doc.pdf","metadata":{"section_title":"Cabeceras"}}]}""";
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        });

        McpKnowledgeRetriever retriever = new McpKnowledgeRetriever(mcpUrl(), new ObjectMapper());

        RetrievedContext context = retriever.retrieve("¿Qué cabeceras requiere el login?");

        assertThat(context.chunks()).hasSize(1);
        assertThat(context.chunks().get(0).id()).isEqualTo("doc.pdf::1");
        assertThat(context.chunks().get(0).document()).isEqualTo("doc.pdf");
        assertThat(context.chunks().get(0).metadata()).containsEntry("section_title", "Cabeceras");
    }

    @Test
    void propagatesARequestIdHeaderToTheMcp() throws IOException {
        java.util.concurrent.atomic.AtomicReference<String> seenHeader = new java.util.concurrent.atomic.AtomicReference<>();
        fakeMcp = startFakeMcp((exchange, requestId) -> {
            seenHeader.set(exchange.getRequestHeaders().getFirst("X-Request-Id"));
            byte[] bytes = "{\"chunks\":[]}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        });

        new McpKnowledgeRetriever(mcpUrl(), new ObjectMapper()).retrieve("question");

        assertThat(seenHeader.get()).isNotBlank();
    }

    @Test
    void mapsANon200McpResponseToMcpUnavailableException() throws IOException {
        fakeMcp = startFakeMcp((exchange, requestId) -> {
            byte[] bytes = "internal error".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(500, bytes.length);
            exchange.getResponseBody().write(bytes);
        });

        McpKnowledgeRetriever retriever = new McpKnowledgeRetriever(mcpUrl(), new ObjectMapper());

        assertThatThrownBy(() -> retriever.retrieve("question"))
                .isInstanceOf(McpUnavailableException.class);
    }

    @Test
    void mapsAConnectionFailureToMcpUnavailableException() {
        // No server started - connection refused.
        McpKnowledgeRetriever retriever = new McpKnowledgeRetriever("http://localhost:1", new ObjectMapper());

        assertThatThrownBy(() -> retriever.retrieve("question"))
                .isInstanceOf(McpUnavailableException.class);
    }

    private interface FakeMcpHandler {
        void handle(com.sun.net.httpserver.HttpExchange exchange, String requestId) throws IOException;
    }

    private HttpServer startFakeMcp(FakeMcpHandler handler) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/tools/search_knowledge", exchange -> {
            try {
                handler.handle(exchange, exchange.getRequestHeaders().getFirst("X-Request-Id"));
            } finally {
                exchange.close();
            }
        });
        server.start();
        return server;
    }

    private String mcpUrl() {
        return "http://localhost:" + fakeMcp.getAddress().getPort();
    }
}
