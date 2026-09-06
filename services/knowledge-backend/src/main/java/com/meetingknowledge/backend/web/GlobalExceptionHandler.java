package com.meetingknowledge.backend.web;

import com.meetingknowledge.backend.llm.LlmProviderException;
import com.meetingknowledge.backend.retriever.McpUnavailableException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/** Maps internal failures to the HTTP error codes frozen in docs/contracts.md. No stack traces to the browser. */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(McpUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public Map<String, String> handleMcpUnavailable(McpUnavailableException e) {
        return Map.of("error", ErrorMessages.forError(e));
    }

    @ExceptionHandler(LlmProviderException.class)
    @ResponseStatus(HttpStatus.BAD_GATEWAY)
    public Map<String, String> handleLlmProviderFailure(LlmProviderException e) {
        return Map.of("error", ErrorMessages.forError(e));
    }
}
