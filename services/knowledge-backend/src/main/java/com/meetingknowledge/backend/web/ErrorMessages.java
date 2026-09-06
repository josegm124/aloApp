package com.meetingknowledge.backend.web;

import com.meetingknowledge.backend.llm.LlmProviderException;
import com.meetingknowledge.backend.retriever.McpUnavailableException;

/**
 * Shared user-facing error text (codex plan section 19) - used by both GlobalExceptionHandler
 * (the non-streaming /api/questions path, via Spring's exception resolution) and
 * QuestionController's SSE error event (which can't reuse @ExceptionHandler once the response
 * has already started streaming). No stack traces or provider-specific details reach the browser.
 */
final class ErrorMessages {

    private ErrorMessages() {
    }

    static String forError(Throwable error) {
        if (error instanceof McpUnavailableException) {
            return "No fue posible consultar la base de conocimiento.";
        }
        if (error instanceof LlmProviderException) {
            return "El proveedor de respuestas falló.";
        }
        return "Ocurrió un error interno.";
    }
}
