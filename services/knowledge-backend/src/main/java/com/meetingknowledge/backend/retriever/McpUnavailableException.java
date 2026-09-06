package com.meetingknowledge.backend.retriever;

/** Thrown when the MCP knowledge server (or a dependency of it) can't be reached or errors out. */
public class McpUnavailableException extends RuntimeException {
    public McpUnavailableException(String message) {
        super(message);
    }

    public McpUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
