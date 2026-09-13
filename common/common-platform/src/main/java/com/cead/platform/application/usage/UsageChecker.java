package com.cead.platform.application.usage;

import com.cead.platform.domain.usage.UsageCounterRepository;
import com.cead.platform.domain.usage.UsageLimitProvider;
import com.cead.platform.domain.usage.UsagePeriod;
import com.cead.platform.domain.usage.UsagePeriodProvider;
import com.cead.platform.domain.user.UserId;
import org.springframework.stereotype.Service;

/**
 * Generic usage mechanism (F003, corrected in F004A): independent counters per product, lazy
 * period rollover (no cron reset - a new period is simply a key nobody has written yet), warning
 * at <=10% remaining, block at 0. The limit itself is never hardcoded here - see
 * {@link UsageLimitProvider}. The period itself is never computed here either - see
 * {@link UsagePeriodProvider} (F004A: this class no longer assumes a calendar month).
 *
 * <p><b>Reserve/release, not check-then-increment (F004A).</b> {@link #reserve} atomically
 * consumes one unit of allowance <em>before</em> the caller executes its business/provider
 * operation - this is the hard, race-free quota gate (see
 * {@link UsageCounterRepository#reserve}). If that operation then fails, the caller must call
 * {@link #release} so the reservation is given back; only a successful business execution keeps
 * consuming its one unit. This is deliberately not a plain "check, then execute, then increment
 * on success" flow: that shape reopens a wide race window (any two concurrent callers can both
 * pass a read-only check before either finishes its business operation, and both then increment,
 * pushing usage past the limit) - see epcc-progress.md's F004A session for the full analysis.
 */
@Service
public class UsageChecker {

    private static final double WARNING_THRESHOLD = 0.10;

    private final UsageCounterRepository repository;
    private final UsageLimitProvider limitProvider;
    private final UsagePeriodProvider periodProvider;

    public UsageChecker(
            UsageCounterRepository repository, UsageLimitProvider limitProvider, UsagePeriodProvider periodProvider) {
        this.repository = repository;
        this.limitProvider = limitProvider;
        this.periodProvider = periodProvider;
    }

    /**
     * Atomically reserves one unit of {@code product}'s allowance for the caller's current period.
     * Call this before executing the guarded business/provider operation; call {@link #release}
     * with the returned result's {@link UsageCheckResult#period()} if that operation does not
     * complete successfully.
     *
     * @throws com.cead.platform.domain.usage.UsageLimitExceededException if the period's
     *     allowance is already exhausted - the caller must not execute the business operation
     */
    public UsageCheckResult reserve(UserId userId, String product) {
        UsagePeriod period = periodProvider.currentPeriod(userId, product);
        long limit = limitProvider.monthlyLimitFor(product);
        long used = repository.reserve(userId, product, period.periodId(), limit);
        long remaining = Math.max(0, limit - used);
        boolean warning = limit > 0 && remaining <= Math.ceil(limit * WARNING_THRESHOLD);
        return new UsageCheckResult(product, period.periodId(), used, limit, remaining, warning);
    }

    /**
     * Releases the one unit a prior {@link #reserve} call consumed, because the business
     * operation it guarded did not complete successfully. Pass the exact {@code periodId}
     * {@link #reserve} returned (a period rollover mid-call must not release the wrong period's
     * counter). Safe to call defensively - never throws.
     */
    public void release(UserId userId, String product, String periodId) {
        repository.release(userId, product, periodId);
    }
}
