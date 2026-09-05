package com.cead.prospect.domain.execution;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Everything one execution knows about itself: identity, operation, timing, counters and the
 * optional business keys worth logging (campaign, audience, deduplication strategy).
 *
 * <p>Deliberately holds no records and no credentials — only metadata. It is created by the use
 * case, threaded through the stages, and read back when building the response.
 */
public class ExecutionContext {

    private final ExecutionId executionId;
    private final Operation operation;
    private final Instant startedAt;
    private final ExecutionStats stats = new ExecutionStats();
    private final Map<String, String> attributes = new LinkedHashMap<>();

    private ExecutionContext(ExecutionId executionId, Operation operation, Instant startedAt) {
        this.executionId = executionId;
        this.operation = operation;
        this.startedAt = startedAt;
    }

    public static ExecutionContext start(Operation operation) {
        return new ExecutionContext(ExecutionId.generate(), operation, Instant.now());
    }

    /**
     * Records a business key for the log line (for example {@code campaignId}).
     *
     * <p>Only non-sensitive identifiers belong here. Never put a credential, an email address or a
     * phone number in an attribute.
     */
    public ExecutionContext attribute(String key, String value) {
        if (value != null && !value.isBlank()) {
            attributes.put(key, value);
        }
        return this;
    }

    public ExecutionId executionId() {
        return executionId;
    }

    public Operation operation() {
        return operation;
    }

    public Instant startedAt() {
        return startedAt;
    }

    public ExecutionStats stats() {
        return stats;
    }

    public Map<String, String> attributes() {
        return Map.copyOf(attributes);
    }

    public long durationMs() {
        return Duration.between(startedAt, Instant.now()).toMillis();
    }
}
