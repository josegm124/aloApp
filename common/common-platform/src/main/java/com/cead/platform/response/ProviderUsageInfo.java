package com.cead.platform.response;

/**
 * Additive extension to the generic SaaS response envelope, for a product whose own provider
 * exposes independent credit/usage state (F005: Lusha) - separate from, and never merged with,
 * this envelope's own {@link UsageInfo} (aloApp's own per-product business-execution quota).
 *
 * <p>{@code estimatedCredits} (aloApp's pre-flight estimate) and {@code creditsCharged} (the
 * provider's own actual post-operation charge) are kept as distinct fields on purpose - they may
 * differ, and neither is ever presented as the other. {@code creditScope} is a plain string (e.g.
 * {@code "ACCOUNT_SHARED_POOL"}, {@code "UNKNOWN"}) rather than a product-specific enum type, so
 * this generic module still knows nothing about Lusha specifically - only the string values a
 * product chooses to put here.
 */
public record ProviderUsageInfo(
        String provider,
        Long creditsTotal,
        Long creditsUsed,
        Long creditsAvailable,
        Long estimatedCredits,
        Long creditsCharged,
        Long creditsRemaining,
        String creditScope) {}
