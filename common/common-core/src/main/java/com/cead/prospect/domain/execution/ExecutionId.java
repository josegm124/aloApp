package com.cead.prospect.domain.execution;

import java.util.UUID;

/**
 * Correlation identifier for one end-to-end execution.
 *
 * <p>The same value appears in the log lines, in the exported file's metadata row, and in the HTTP
 * response — including error responses — so any result can be traced back to its log entries
 * without a database.
 */
public record ExecutionId(String value) {

    public ExecutionId {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("executionId must not be blank");
        }
    }

    public static ExecutionId generate() {
        return new ExecutionId(UUID.randomUUID().toString());
    }

    @Override
    public String toString() {
        return value;
    }
}
