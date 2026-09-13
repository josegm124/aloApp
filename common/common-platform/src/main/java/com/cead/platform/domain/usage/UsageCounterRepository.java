package com.cead.platform.domain.usage;

import com.cead.platform.domain.user.UserId;

/**
 * Outbound port for per-product, per-period usage counters. {@code periodId} is an opaque caller-
 * supplied key (see {@link UsagePeriodProvider}) - a new period is simply a key nobody has written
 * yet, so a new period's counter starts at zero with no cron/reset job required (the approved
 * low-cost lazy-period approach).
 *
 * <p>F004A: {@code reserve}/{@code release} replace the old combined
 * check-then-unconditionally-increment shape. {@code reserve} is a single atomic, conditional
 * write - it enforces the limit itself, so no caller-side "read, then decide, then write" gap can
 * let concurrent callers push the counter past the configured limit. {@code release} is the
 * compensating action for a reservation whose guarded business operation did not complete
 * successfully.
 */
public interface UsageCounterRepository {

    long getUsed(UserId userId, String product, String periodId);

    /**
     * Atomically increments the counter for (userId, product, periodId) only if doing so would
     * not take it past {@code limit} - a single conditional write, so the limit is enforced
     * exactly even under concurrent callers. Returns the new total (including this reservation).
     *
     * @throws UsageLimitExceededException if the limit has already been reached - nothing is
     *     written, and the caller must not execute the business operation this would have guarded
     */
    long reserve(UserId userId, String product, String periodId, long limit);

    /**
     * Atomically releases one previously reserved unit (decrements by 1, floored at zero) -
     * call this once a reservation's guarded business operation did not complete successfully.
     * Never throws: releasing a unit that was already released (or never existed) is a safe
     * no-op, since a compensating action must never mask the failure that triggered it.
     */
    void release(UserId userId, String product, String periodId);
}
