package com.cead.prospect.application.lusha.saas;

import com.cead.prospect.domain.model.lusha.CreditScope;

/**
 * An aloApp-level estimate only - never claimed as a provider-guaranteed reservation (Lusha
 * exposes no dedicated quote/reservation endpoint; see F005 planning §13). {@code
 * requiresConfirmation} is false only when the estimate is zero (nothing would actually be
 * spent) - any nonzero estimate always requires {@code confirmSpend=true} on the follow-up reveal.
 */
public record LushaQuote(
        int estimatedCredits, long creditsAvailable, long creditsAvailableAfter, CreditScope creditScope, boolean requiresConfirmation) {}
