package com.cead.platform.application.usage;

import com.cead.platform.domain.usage.UsageCounterRepository;
import com.cead.platform.domain.usage.UsageLimitExceededException;
import com.cead.platform.domain.usage.UsageLimitProvider;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Service;

/**
 * Minimal generic usage mechanism (F003): independent counters per product, lazy period rollover
 * (no cron reset - a new calendar month is simply a key nobody has incremented yet), warning at
 * <=10% remaining, block at 0. The limit itself is never hardcoded here - see
 * {@link UsageLimitProvider}.
 */
@Service
public class UsageChecker {

    private static final DateTimeFormatter PERIOD_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final double WARNING_THRESHOLD = 0.10;

    private final UsageCounterRepository repository;
    private final UsageLimitProvider limitProvider;
    private final Clock clock;

    public UsageChecker(UsageCounterRepository repository, UsageLimitProvider limitProvider, Clock clock) {
        this.repository = repository;
        this.limitProvider = limitProvider;
        this.clock = clock;
    }

    /**
     * Checks the current period's usage and, if under the limit, atomically records this call.
     *
     * @throws UsageLimitExceededException if the limit has already been reached - the call is
     *     rejected and NOT counted, since it never happened
     */
    public UsageCheckResult checkAndIncrement(UserId userId, String product) {
        String period = currentPeriod();
        long limit = limitProvider.monthlyLimitFor(product);
        long usedSoFar = repository.getUsed(userId, product, period);

        if (usedSoFar >= limit) {
            throw new UsageLimitExceededException(product, period, limit);
        }

        long used = repository.incrementAndGet(userId, product, period);
        long remaining = Math.max(0, limit - used);
        boolean warning = limit > 0 && remaining <= Math.ceil(limit * WARNING_THRESHOLD);
        return new UsageCheckResult(product, period, used, limit, remaining, warning);
    }

    private String currentPeriod() {
        return YearMonth.now(clock).format(PERIOD_FORMAT);
    }
}
