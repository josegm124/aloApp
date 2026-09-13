package com.cead.platform.support;

import com.cead.platform.domain.usage.UsagePeriod;
import com.cead.platform.domain.usage.UsagePeriodProvider;
import com.cead.platform.domain.user.UserId;
import java.time.Instant;

/**
 * Unit-test-only fixture. Deliberately not calendar-month-shaped by default (a bare period id
 * like {@code "TEST-PERIOD-1"}) so tests can't accidentally pass by relying on
 * {@code UsageChecker} secretly still assuming a {@code YearMonth} - it must treat whatever this
 * returns as an opaque string.
 */
public class FixedUsagePeriodProvider implements UsagePeriodProvider {

    private final String periodId;

    public FixedUsagePeriodProvider(String periodId) {
        this.periodId = periodId;
    }

    public FixedUsagePeriodProvider() {
        this("TEST-PERIOD-1");
    }

    @Override
    public UsagePeriod currentPeriod(UserId userId, String product) {
        return new UsagePeriod(periodId, Instant.EPOCH, Instant.EPOCH.plusSeconds(1));
    }
}
