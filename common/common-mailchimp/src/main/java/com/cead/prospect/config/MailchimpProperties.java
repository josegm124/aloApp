package com.cead.prospect.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Mailchimp client tuning.
 *
 * <p>No credentials here by design — the API key and the data-center prefix come from the macOS
 * Keychain. Putting them in a properties file is exactly what this application must not do.
 *
 * @param pageSize records per page; the Mailchimp maximum is 1000
 * @param maxRetries retries for read-only GETs only; imports are never blindly retried
 * @param maxConcurrentCampaignExports upper bound on campaigns processed in parallel during an
 *     all-campaigns export. Mailchimp's documented hard ceiling is 10 simultaneous connections per
 *     API key (a 429 above that); capped here at 8 — 20% below the limit — to leave headroom for
 *     the account's other API usage and for Mailchimp's own connection bookkeeping. Bounded to
 *     1..10 in validation so no configuration can exceed Mailchimp's actual limit.
 * @param baseUrlOverride replaces the derived {@code https://{dc}.api.mailchimp.com/3.0} host.
 *     Empty in normal use; set by integration tests to target a local mock server.
 */
@ConfigurationProperties(prefix = "app.mailchimp")
@Validated
public record MailchimpProperties(
        Duration connectTimeout,
        Duration readTimeout,
        @Min(1) @Max(1000) int pageSize,
        @Min(0) @Max(5) int maxRetries,
        Duration retryInitialBackoff,
        /** Safety valve so a misconfigured account cannot page forever. */
        @Min(1) int maxPages,
        /** Whether campaign exports also fetch per-recipient activity (an extra call per campaign). */
        boolean includeRecipientActivity,
        String baseUrlOverride,
        @Min(1) @Max(10) int maxConcurrentCampaignExports) {

    public MailchimpProperties {
        connectTimeout = connectTimeout == null ? Duration.ofSeconds(10) : connectTimeout;
        readTimeout = readTimeout == null ? Duration.ofSeconds(60) : readTimeout;
        retryInitialBackoff =
                retryInitialBackoff == null ? Duration.ofSeconds(2) : retryInitialBackoff;
        // 0 means unset (YAML omitted it, or a test built this record with the old constructor
        // shape) — default to the 20%-below-limit value rather than serialising to 1-at-a-time.
        maxConcurrentCampaignExports = maxConcurrentCampaignExports <= 0 ? 8 : maxConcurrentCampaignExports;
    }
}
