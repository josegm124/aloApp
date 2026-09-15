package com.cead.platform.application.billing;

import com.cead.platform.domain.billing.InvalidRedirectUrlException;
import java.util.Set;

/**
 * Closes a real open-redirect gap: Checkout's {@code successUrl}/{@code cancelUrl} and Portal's
 * {@code returnUrl} are client-supplied and, until this, were passed straight to Stripe with no
 * validation - Stripe redirects the browser there verbatim after checkout/portal completes.
 * Environment-driven (never hardcoded), same "no vendor/business data baked into code" rule as
 * {@link StripeProductCatalog}'s Price ids. Fails closed: an empty allowlist (unconfigured)
 * rejects every redirect rather than silently allowing any origin through.
 */
public class AllowedRedirectOrigins {

    private final Set<String> allowedOrigins;

    public AllowedRedirectOrigins(Set<String> allowedOrigins) {
        this.allowedOrigins = Set.copyOf(allowedOrigins);
    }

    /** @throws InvalidRedirectUrlException if {@code url} doesn't start with one of the configured allowed origins. */
    public void require(String url) {
        if (url == null || allowedOrigins.stream().noneMatch(url::startsWith)) {
            throw new InvalidRedirectUrlException();
        }
    }
}
