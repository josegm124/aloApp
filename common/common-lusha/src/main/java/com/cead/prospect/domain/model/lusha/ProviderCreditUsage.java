package com.cead.prospect.domain.model.lusha;

import java.time.Instant;

/**
 * A live snapshot of Lusha's own provider-side credit balance for the credential the current
 * integration uses - never aloApp's own {@code LUSHA_MONTHLY_REQUEST_LIMIT} business quota, which
 * is a completely separate system (see {@code UsageChecker}).
 *
 * <p>This is deliberately not a persisted ledger: {@code observedAt} marks the instant this
 * snapshot was read from Lusha, and nothing in this application ever treats an old snapshot as
 * still-current when authorizing a material spend - a fresh {@link
 * com.cead.prospect.application.port.LushaClient#getCreditUsage()} call is always made
 * immediately before that decision.
 *
 * @param creditsTotal the account's total credit allocation, when the provider reports one
 * @param creditsUsed credits already consumed in the current allocation period, when reported
 * @param creditsAvailable credits still spendable right now - the only field a spend decision may
 *     rely on
 * @param creditScope what pool {@code creditsAvailable} draws from, or {@link CreditScope#UNKNOWN}
 *     if the provider response does not say
 */
public record ProviderCreditUsage(
        Long creditsTotal, Long creditsUsed, long creditsAvailable, CreditScope creditScope, Instant observedAt) {}
