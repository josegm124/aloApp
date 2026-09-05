package com.cead.prospect.infrastructure.http;

import java.time.Duration;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Runs an outbound call with bounded, exponential-backoff retries.
 *
 * <p>The policy is opt-in twice over: the caller supplies a {@link RetrySpec}, and the call body
 * must additionally raise {@link RetryableCallException} to declare a given failure repeatable.
 * That double gate is intentional — it makes "retry this" an explicit decision at the call site
 * rather than a blanket behaviour that could silently double-charge a Lusha enrich request.
 *
 * <p>When the provider suggests a delay (HTTP {@code Retry-After}), that wins over the computed
 * backoff: the provider knows better than we do when it will be ready.
 */
@Component
public class RetryExecutor {

    private static final Logger log = LoggerFactory.getLogger(RetryExecutor.class);

    public <T> T execute(String operation, RetrySpec spec, Supplier<T> call) {
        int attempt = 0;
        while (true) {
            try {
                return call.get();
            } catch (RetryableCallException retryable) {
                attempt++;
                if (attempt > spec.maxRetries()) {
                    log.warn(
                            "retry exhausted operation={} attempts={} reason={}",
                            operation,
                            attempt,
                            retryable.getMessage());
                    throw retryable.finalFailure();
                }
                Duration wait =
                        retryable.suggestedDelay() != null
                                ? retryable.suggestedDelay()
                                : spec.backoffFor(attempt);
                log.warn(
                        "retrying operation={} attempt={}/{} waitMs={} reason={}",
                        operation,
                        attempt,
                        spec.maxRetries(),
                        wait.toMillis(),
                        retryable.getMessage());
                sleep(wait);
            }
        }
    }

    private void sleep(Duration duration) {
        if (duration.isZero() || duration.isNegative()) {
            return;
        }
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while backing off before a retry", e);
        }
    }
}
