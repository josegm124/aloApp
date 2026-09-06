package com.meetingknowledge.backend.llm;

/** codex plan section 19: "LLM falla -> 502 Bad Gateway". Wraps provider-specific SDK exceptions. */
public class LlmProviderException extends RuntimeException {
    public LlmProviderException(String message, Throwable cause) {
        super(message, cause);
    }
}
