package com.cead.platform.infrastructure.usage;

import com.cead.platform.domain.usage.UsagePeriod;
import com.cead.platform.domain.usage.UsagePeriodProvider;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * NON-AUTHORITATIVE placeholder {@link UsagePeriodProvider} (F004A): a calendar-month period,
 * identical for every user regardless of when their subscription actually started or renews. This
 * stands in only until a real per-user billing-cycle anchor exists - this repo has no Stripe or
 * other subscription persistence yet, so there is nothing to derive a real billing cycle from
 * today. {@code userId}/{@code product} are accepted (matching the port's real shape) but ignored
 * here.
 *
 * <p>A future authoritative implementation (reading a real subscription's billing-anchor date)
 * can replace this class as a drop-in Spring bean swap - {@code UsageChecker},
 * {@code UsageCounterRepository}, and the DynamoDB schema (which only ever stores an opaque
 * {@code periodId} string) all already support that with zero further change.
 */
@Component
public class CalendarMonthUsagePeriodProvider implements UsagePeriodProvider {

    private static final DateTimeFormatter PERIOD_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM");

    private final Clock clock;

    /**
     * Explicitly {@code platformClock} (UTC), never the ambient JVM-default-zone {@code clock}
     * common-core also defines: billing-period boundaries must be identical regardless of the
     * host's timezone. In any context where both beans are present (any *LambdaContext that also
     * loads common-core, e.g. for export-file-naming), an unqualified {@code Clock} parameter
     * named {@code clock} silently autowires to the bean of the same name - the wrong one here -
     * via Spring's by-name tiebreak for ambiguous by-type matches, without ever throwing. Found by
     * inspecting the actual injected instance in a real Lambda context, not by inspection alone.
     */
    public CalendarMonthUsagePeriodProvider(@Qualifier("platformClock") Clock clock) {
        this.clock = clock;
    }

    @Override
    public UsagePeriod currentPeriod(UserId userId, String product) {
        YearMonth month = YearMonth.now(clock);
        Instant start = month.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant end = month.plusMonths(1).atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        return new UsagePeriod(month.format(PERIOD_FORMAT), start, end);
    }
}
