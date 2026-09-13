package com.cead.platform.domain.usage;

import java.time.Instant;

/**
 * One usage-accounting window for a (userId, product) pair. {@code periodId} is the opaque
 * storage key {@link UsageCounterRepository} keys counters by - {@code start}/{@code end} are
 * carried for callers that need the window's real boundaries (e.g. reporting "resets on ..."),
 * but the application layer only ever treats {@code periodId} as an opaque string.
 */
public record UsagePeriod(String periodId, Instant start, Instant end) {}
