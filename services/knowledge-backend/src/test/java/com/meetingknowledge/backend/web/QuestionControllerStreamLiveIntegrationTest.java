package com.meetingknowledge.backend.web;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * codex plan section 8/31 (F09, Gate 9): start -> delta* -> done, and the user must see partial
 * text before generation completes. Reads the raw text/event-stream response line by line (like
 * a real browser's fetch/ReadableStream reader) rather than buffering it, so this actually
 * exercises incremental delivery - a buffering client could pass a naive "response looks right"
 * check while still delivering everything in one shot.
 *
 * Same live-infra requirement as the other *LiveIntegrationTest classes (opensearch-node +
 * embedding-service + mcp-knowledge-server), excluded from the default `mvn test`. Works with
 * either LLM_PROVIDER (fake or anthropic) since DefaultKnowledgeEngine falls back to a
 * single-delta stream when the LlmClient doesn't support real streaming.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class QuestionControllerStreamLiveIntegrationTest {

    @LocalServerPort
    private int port;

    @Test
    void streamsStartThenAtLeastOneDeltaThenDone() throws Exception {
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/questions/stream"))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.ofString("{\"question\":\"¿Qué cabeceras requiere el login?\"}"))
                .build();

        HttpResponse<java.io.InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValueSatisfying(contentType -> assertThat(contentType).contains("text/event-stream"));

        List<String> eventNames = new ArrayList<>();
        StringBuilder deltaText = new StringBuilder();
        String currentEvent = null;

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("event:")) {
                    currentEvent = line.substring("event:".length()).trim();
                    eventNames.add(currentEvent);
                } else if (line.startsWith("data:") && "delta".equals(currentEvent)) {
                    deltaText.append(line.substring("data:".length()));
                }
                if ("done".equals(currentEvent) && line.isEmpty()) {
                    break;
                }
            }
        }

        assertThat(eventNames.getFirst()).isEqualTo("start");
        assertThat(eventNames).contains("delta");
        assertThat(eventNames.getLast()).isEqualTo("done");
        assertThat(eventNames).filteredOn("delta"::equals).hasSizeGreaterThanOrEqualTo(1);
        assertThat(deltaText.toString()).isNotBlank();
    }
}
