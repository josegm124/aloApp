package com.cead.platform.domain.usage;

import com.cead.platform.domain.user.UserId;

/**
 * Outbound port for per-product, per-period usage counters. {@code period} is an opaque caller-
 * supplied key (F003 uses a "yyyy-MM" month string) - a new period is simply a key nobody has
 * written yet, so a new month's counter starts at zero with no cron/reset job required (the
 * approved low-cost lazy-period approach).
 */
public interface UsageCounterRepository {

    long getUsed(UserId userId, String product, String period);

    /** Atomically increments the counter for (userId, product, period) and returns the new total. */
    long incrementAndGet(UserId userId, String product, String period);
}
