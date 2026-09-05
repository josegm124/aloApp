package com.cead.prospect.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Lusha client tuning and credit guardrails.
 *
 * <p>Every limit here exists to bound spend. Lusha charges per search result and again per revealed
 * data point, so an unbounded paging loop is a financial bug, not just a performance one.
 *
 * @param baseUrl overridable so tests can point at a local mock server
 * @param pageSize Lusha requires 10..100
 * @param maxPages hard ceiling on pages fetched in one request, regardless of what the caller asks
 * @param maxRecordsPerRequest hard ceiling on total contacts returned by one export
 * @param enrichBatchSize Lusha accepts at most 100 ids per enrich call
 * @param maxRetries retries are allowed for search (idempotent-ish) but never for enrich
 */
@ConfigurationProperties(prefix = "app.lusha")
@Validated
public record LushaProperties(
        String baseUrl,
        Duration connectTimeout,
        Duration readTimeout,
        @Min(10) @Max(100) int pageSize,
        @Min(1) @Max(1000) int maxPages,
        @Min(1) int maxRecordsPerRequest,
        @Min(1) @Max(100) int enrichBatchSize,
        @Min(0) @Max(3) int maxRetries,
        Duration retryInitialBackoff) {

    public LushaProperties {
        baseUrl = (baseUrl == null || baseUrl.isBlank()) ? "https://api.lusha.com" : baseUrl;
        connectTimeout = connectTimeout == null ? Duration.ofSeconds(10) : connectTimeout;
        readTimeout = readTimeout == null ? Duration.ofSeconds(60) : readTimeout;
        retryInitialBackoff =
                retryInitialBackoff == null ? Duration.ofSeconds(2) : retryInitialBackoff;
    }
}
