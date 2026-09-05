package com.cead.prospect.exception;

import java.time.Duration;

/** The provider throttled us (HTTP 429). Carries the retry hint when the provider supplied one. */
public class RateLimitException extends ExternalApiException {

    private final Duration retryAfter;

    public RateLimitException(String provider, Duration retryAfter, String technicalDetail) {
        super(
                ErrorCode.RATE_LIMIT_ERROR,
                provider,
                429,
                "The %s API rate limit was reached. Retry later.".formatted(provider),
                technicalDetail);
        this.retryAfter = retryAfter;
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
