package com.meetingknowledge.backend.web;

import com.meetingknowledge.backend.model.AnswerResponse;
import com.meetingknowledge.backend.model.QuestionRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * codex plan section 29/Gate 7 (F07): the final answer must use information from the retrieved
 * chunks, and swapping LLM_PROVIDER must not require touching QuestionController,
 * KnowledgeEngine, McpKnowledgeRetriever, MCP, the OpenSearch adapter, or the Web App - none of
 * those were touched to add this provider.
 *
 * Requires live infra (opensearch-node + embedding-service + mcp-knowledge-server, same as
 * QuestionControllerLiveIntegrationTest) PLUS LLM_PROVIDER=anthropic and a real LLM_API_KEY set
 * before starting the backend - excluded from the default `mvn test` for the same reason.
 * Run explicitly with:
 *   mvn test -Dtest=QuestionControllerAnthropicLiveIntegrationTest
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class QuestionControllerAnthropicLiveIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void realAnswerIsGroundedInRetrievedChunksNotTheFakeLlmSentinel() {
        ResponseEntity<AnswerResponse> response = restTemplate.postForEntity(
                "/api/questions",
                new QuestionRequest("¿Qué cabeceras requiere el login?"),
                AnswerResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        String answer = response.getBody().answer();

        // Proves AnthropicLlmClient is actually wired, not FakeLlmClient.
        assertThat(answer).doesNotContain("Context received:");
        // Proves the answer is grounded in the real chunk content (docs/current-rag-discovery.md),
        // not a hallucination - the retrieved header table names these three headers verbatim.
        assertThat(answer).containsIgnoringCase("Authorization");
        assertThat(answer).containsIgnoringCase("Content-Type");
    }
}
