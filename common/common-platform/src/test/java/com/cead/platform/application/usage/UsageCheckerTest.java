package com.cead.platform.application.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.domain.usage.UsageLimitExceededException;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.FixedUsageLimitProvider;
import com.cead.platform.support.FixedUsagePeriodProvider;
import com.cead.platform.support.InMemoryUsageCounterRepository;
import org.junit.jupiter.api.Test;

class UsageCheckerTest {

    @Test
    void firstReserveInAPeriodStartsAtOne() {
        UsageChecker checker =
                new UsageChecker(
                        new InMemoryUsageCounterRepository(), new FixedUsageLimitProvider(100), new FixedUsagePeriodProvider());

        UsageCheckResult result = checker.reserve(UserId.generate(), "MAILCHIMP");

        assertThat(result.used()).isEqualTo(1);
        assertThat(result.limit()).isEqualTo(100);
        assertThat(result.remaining()).isEqualTo(99);
        assertThat(result.period()).isEqualTo("TEST-PERIOD-1");
    }

    @Test
    void blocksAtTheLimit_andDoesNotCountTheRejectedCall() {
        var repository = new InMemoryUsageCounterRepository();
        UsageChecker checker = new UsageChecker(repository, new FixedUsageLimitProvider(2), new FixedUsagePeriodProvider());
        UserId userId = UserId.generate();

        checker.reserve(userId, "MAILCHIMP");
        checker.reserve(userId, "MAILCHIMP");

        assertThatThrownBy(() -> checker.reserve(userId, "MAILCHIMP")).isInstanceOf(UsageLimitExceededException.class);
        assertThat(repository.getUsed(userId, "MAILCHIMP", "TEST-PERIOD-1")).isEqualTo(2);
    }

    @Test
    void warnsAtTenPercentRemaining() {
        UsageChecker checker =
                new UsageChecker(
                        new InMemoryUsageCounterRepository(), new FixedUsageLimitProvider(10), new FixedUsagePeriodProvider());
        UserId userId = UserId.generate();

        UsageCheckResult result = null;
        for (int i = 0; i < 9; i++) {
            result = checker.reserve(userId, "MAILCHIMP");
        }

        assertThat(result.used()).isEqualTo(9);
        assertThat(result.remaining()).isEqualTo(1);
        assertThat(result.warning()).isTrue();
    }

    @Test
    void noWarningWellAboveTenPercentRemaining() {
        UsageChecker checker =
                new UsageChecker(
                        new InMemoryUsageCounterRepository(), new FixedUsageLimitProvider(10), new FixedUsagePeriodProvider());

        UsageCheckResult result = checker.reserve(UserId.generate(), "MAILCHIMP");

        assertThat(result.warning()).isFalse();
    }

    @Test
    void countersAreIndependentPerProduct() {
        var repository = new InMemoryUsageCounterRepository();
        UsageChecker checker = new UsageChecker(repository, new FixedUsageLimitProvider(100), new FixedUsagePeriodProvider());
        UserId userId = UserId.generate();

        checker.reserve(userId, "MAILCHIMP");
        checker.reserve(userId, "MAILCHIMP");
        checker.reserve(userId, "LUSHA");

        assertThat(repository.getUsed(userId, "MAILCHIMP", "TEST-PERIOD-1")).isEqualTo(2);
        assertThat(repository.getUsed(userId, "LUSHA", "TEST-PERIOD-1")).isEqualTo(1);
    }

    @Test
    void releaseGivesBackTheReservedUnit() {
        var repository = new InMemoryUsageCounterRepository();
        UsageChecker checker = new UsageChecker(repository, new FixedUsageLimitProvider(1), new FixedUsagePeriodProvider());
        UserId userId = UserId.generate();

        UsageCheckResult reserved = checker.reserve(userId, "MAILCHIMP");
        checker.release(userId, "MAILCHIMP", reserved.period());

        // The unit was given back - a second reserve within the same (limit=1) period succeeds.
        UsageCheckResult secondAttempt = checker.reserve(userId, "MAILCHIMP");
        assertThat(secondAttempt.used()).isEqualTo(1);
    }

    @Test
    void releaseIsSafeToCallWhenNothingWasEverReserved() {
        UsageChecker checker =
                new UsageChecker(
                        new InMemoryUsageCounterRepository(), new FixedUsageLimitProvider(10), new FixedUsagePeriodProvider());

        checker.release(UserId.generate(), "MAILCHIMP", "TEST-PERIOD-1");
        // No exception - a compensating action must never throw.
    }

    @Test
    void periodIdComesFromTheInjectedProviderNotFromAnyInternalCalendarLogic() {
        var repository = new InMemoryUsageCounterRepository();
        UsageChecker checker =
                new UsageChecker(repository, new FixedUsageLimitProvider(100), new FixedUsagePeriodProvider("CYCLE-2026-Q3-WEEK-2"));
        UserId userId = UserId.generate();

        UsageCheckResult result = checker.reserve(userId, "MAILCHIMP");

        assertThat(result.period()).isEqualTo("CYCLE-2026-Q3-WEEK-2");
        assertThat(repository.getUsed(userId, "MAILCHIMP", "CYCLE-2026-Q3-WEEK-2")).isEqualTo(1);
    }

    @Test
    void twoDifferentPeriodIdsMaintainIndependentCounters_andANewPeriodStartsFromZero() {
        var repository = new InMemoryUsageCounterRepository();
        UsageChecker periodOneChecker =
                new UsageChecker(repository, new FixedUsageLimitProvider(2), new FixedUsagePeriodProvider("PERIOD-1"));
        UsageChecker periodTwoChecker =
                new UsageChecker(repository, new FixedUsageLimitProvider(2), new FixedUsagePeriodProvider("PERIOD-2"));
        UserId userId = UserId.generate();

        periodOneChecker.reserve(userId, "MAILCHIMP");
        periodOneChecker.reserve(userId, "MAILCHIMP");
        assertThatThrownBy(() -> periodOneChecker.reserve(userId, "MAILCHIMP"))
                .isInstanceOf(UsageLimitExceededException.class);

        // A different period is a fresh counter, unaffected by period 1 being exhausted.
        UsageCheckResult periodTwoFirstCall = periodTwoChecker.reserve(userId, "MAILCHIMP");
        assertThat(periodTwoFirstCall.used()).isEqualTo(1);
        assertThat(repository.getUsed(userId, "MAILCHIMP", "PERIOD-1")).isEqualTo(2);
        assertThat(repository.getUsed(userId, "MAILCHIMP", "PERIOD-2")).isEqualTo(1);
    }
}
