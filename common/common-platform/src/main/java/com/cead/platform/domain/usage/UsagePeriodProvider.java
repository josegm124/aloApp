package com.cead.platform.domain.usage;

import com.cead.platform.domain.user.UserId;

/**
 * Outbound port for the current usage-accounting period. F004A: period identity is supplied
 * externally rather than computed inline by the usage-checking logic itself, so a future
 * authoritative implementation (per-user Stripe/subscription billing-cycle anchors, not built yet)
 * can replace whatever implementation is wired today as a drop-in Spring bean swap - no change to
 * {@code UsageChecker}, {@link UsageCounterRepository}, or DynamoDB schema required.
 */
public interface UsagePeriodProvider {

    UsagePeriod currentPeriod(UserId userId, String product);
}
