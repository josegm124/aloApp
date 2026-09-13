package com.cead.platform.application.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.domain.usage.UsageLimitExceededException;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.FixedUsageLimitProvider;
import com.cead.platform.support.InMemoryUsageCounterRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class UsageCheckerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-15T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void firstCallInAPeriodStartsAtOne() {
        UsageChecker checker =
                new UsageChecker(new InMemoryUsageCounterRepository(), new FixedUsageLimitProvider(100), clock);

        UsageCheckResult result = checker.checkAndIncrement(UserId.generate(), "MAILCHIMP");

        assertThat(result.used()).isEqualTo(1);
        assertThat(result.limit()).isEqualTo(100);
        assertThat(result.remaining()).isEqualTo(99);
        assertThat(result.period()).isEqualTo("2026-09");
    }

    @Test
    void blocksAtTheLimit_andDoesNotCountTheRejectedCall() {
        var repository = new InMemoryUsageCounterRepository();
        UsageChecker checker = new UsageChecker(repository, new FixedUsageLimitProvider(2), clock);
        UserId userId = UserId.generate();

        checker.checkAndIncrement(userId, "MAILCHIMP");
        checker.checkAndIncrement(userId, "MAILCHIMP");

        assertThatThrownBy(() -> checker.checkAndIncrement(userId, "MAILCHIMP"))
                .isInstanceOf(UsageLimitExceededException.class);
        assertThat(repository.getUsed(userId, "MAILCHIMP", "2026-09")).isEqualTo(2);
    }

    @Test
    void warnsAtTenPercentRemaining() {
        UsageChecker checker =
                new UsageChecker(new InMemoryUsageCounterRepository(), new FixedUsageLimitProvider(10), clock);
        UserId userId = UserId.generate();

        UsageCheckResult result = null;
        for (int i = 0; i < 9; i++) {
            result = checker.checkAndIncrement(userId, "MAILCHIMP");
        }

        assertThat(result.used()).isEqualTo(9);
        assertThat(result.remaining()).isEqualTo(1);
        assertThat(result.warning()).isTrue();
    }

    @Test
    void countersAreIndependentPerProduct() {
        var repository = new InMemoryUsageCounterRepository();
        UsageChecker checker = new UsageChecker(repository, new FixedUsageLimitProvider(100), clock);
        UserId userId = UserId.generate();

        checker.checkAndIncrement(userId, "MAILCHIMP");
        checker.checkAndIncrement(userId, "MAILCHIMP");
        checker.checkAndIncrement(userId, "LUSHA");

        assertThat(repository.getUsed(userId, "MAILCHIMP", "2026-09")).isEqualTo(2);
        assertThat(repository.getUsed(userId, "LUSHA", "2026-09")).isEqualTo(1);
    }
}
