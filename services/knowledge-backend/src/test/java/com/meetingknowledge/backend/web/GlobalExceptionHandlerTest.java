package com.meetingknowledge.backend.web;

import com.meetingknowledge.backend.llm.LlmProviderException;
import com.meetingknowledge.backend.retriever.McpUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

/** codex plan section 19: LLM failure -> 502, MCP/OpenSearch unavailable -> 503. No stack traces leak to the browser. */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void mcpUnavailableMapsTo503WithNoStackTrace() throws Exception {
        var response = handler.handleMcpUnavailable(new McpUnavailableException("boom", new RuntimeException("cause")));

        assertThat(responseStatusOf("handleMcpUnavailable")).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response).containsOnlyKeys("error");
        assertThat(response.get("error")).doesNotContain("boom", "RuntimeException", "cause");
    }

    @Test
    void llmProviderFailureMapsTo502WithNoStackTrace() throws Exception {
        var response = handler.handleLlmProviderFailure(new LlmProviderException("Anthropic request failed", new RuntimeException("401 unauthorized")));

        assertThat(responseStatusOf("handleLlmProviderFailure")).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(response).containsOnlyKeys("error");
        assertThat(response.get("error")).doesNotContain("401", "unauthorized", "Anthropic request failed");
    }

    private HttpStatus responseStatusOf(String methodName) throws NoSuchMethodException {
        Method method = GlobalExceptionHandler.class.getMethod(methodName,
                methodName.contains("Mcp") ? McpUnavailableException.class : LlmProviderException.class);
        Annotation annotation = method.getAnnotation(ResponseStatus.class);
        return ((ResponseStatus) annotation).value();
    }
}
