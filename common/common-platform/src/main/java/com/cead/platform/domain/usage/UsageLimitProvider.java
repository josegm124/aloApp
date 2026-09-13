package com.cead.platform.domain.usage;

/**
 * Outbound port for the configured monthly request limit per product. Deliberately NOT a
 * hardcoded business number anywhere in this module: the real Mailchimp (or any other product's)
 * limit is a commercial decision that has not been made yet. Implementations must fail fast
 * (never silently default) when a limit is not explicitly configured for the requested product.
 */
public interface UsageLimitProvider {

    long monthlyLimitFor(String product);
}
