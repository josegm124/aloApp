package com.cead.prospect.infrastructure.http;

import java.time.Duration;

/**
 * Marker thrown by a call body to tell {@link RetryExecutor} that this particular failure is worth
 * repeating (a 5xx, a 429, a socket timeout).
 *
 * <p>Anything else propagates immediately, which is the safe default: a call is only retried when
 * the adapter has positively decided it is safe to do so.
 */
public class RetryableCallException extends RuntimeException {

    private final transient Duration suggestedDelay;
    private final transient RuntimeException finalFailure;

    public RetryableCallException(
            String message, Duration suggestedDelay, RuntimeException finalFailure) {
        super(message);
        this.suggestedDelay = suggestedDelay;
        this.finalFailure = finalFailure;
    }

    /** Provider-supplied wait hint (e.g. {@code Retry-After}), or {@code null}. */
    public Duration suggestedDelay() {
        return suggestedDelay;
    }

    /** The exception to surface once retries are exhausted. */
    public RuntimeException finalFailure() {
        return finalFailure;
    }
}
