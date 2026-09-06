package com.meetingknowledge.backend.web;

import com.meetingknowledge.backend.model.AnswerResponse;
import com.meetingknowledge.backend.model.QuestionRequest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * codex plan section 27/Gate 5: POST /api/questions must trigger a REAL query against
 * mcp-knowledge-server/OpenSearch/embedding-service and end in an HTTP response - not a mock.
 *
 * Requires live local infra (same as docs/local-run.md will document): opensearch-node and
 * embedding-service (docker compose) plus mcp-knowledge-server (mvn spring-boot:run) all up
 * at their default ports before running this test. Unlike McpKnowledgeRetrieverTest (F04,
 * which fakes the MCP), this one exercises the entire real chain end to end.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class QuestionControllerLiveIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void realQuestionFlowsThroughMcpAndOpenSearchToAnHttpResponse() {
        ResponseEntity<AnswerResponse> response = restTemplate.postForEntity(
                "/api/questions",
                new QuestionRequest("¿Qué cabeceras requiere el login?"),
                AnswerResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        // FakeLlmClient echoes the chunk count from real retrieval - "0 chunks" would mean
        // retrieval didn't actually happen (index empty, or dependency silently no-opped).
        assertThat(response.getBody().answer())
                .startsWith("Context received:")
                .isNotEqualTo("Context received: 0 chunks");
    }

    @Test
    void blankQuestionStillReturns400WithLiveInfra() {
        ResponseEntity<String> response = restTemplate.postForEntity(
                "/api/questions", new QuestionRequest(""), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
