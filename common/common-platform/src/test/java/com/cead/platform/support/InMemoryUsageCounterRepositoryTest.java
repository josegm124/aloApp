package com.cead.platform.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.platform.domain.usage.UsageLimitExceededException;
import com.cead.platform.domain.user.UserId;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** Fast, no-Docker-required companion to DynamoDbUsageCounterRepositoryIT's concurrency proof. */
class InMemoryUsageCounterRepositoryTest {

    @Test
    void reserveAndReleaseRoundTrip() {
        InMemoryUsageCounterRepository repository = new InMemoryUsageCounterRepository();
        UserId userId = UserId.generate();

        repository.reserve(userId, "MAILCHIMP", "P1", 5);
        repository.release(userId, "MAILCHIMP", "P1");

        assertThat(repository.getUsed(userId, "MAILCHIMP", "P1")).isZero();
    }

    @Test
    void releaseNeverGoesNegative() {
        InMemoryUsageCounterRepository repository = new InMemoryUsageCounterRepository();
        UserId userId = UserId.generate();

        repository.release(userId, "MAILCHIMP", "P1");
        repository.release(userId, "MAILCHIMP", "P1");

        assertThat(repository.getUsed(userId, "MAILCHIMP", "P1")).isZero();
    }

    @Test
    void reserveNeverExceedsTheLimitUnderConcurrentContention() throws Exception {
        InMemoryUsageCounterRepository repository = new InMemoryUsageCounterRepository();
        UserId userId = UserId.generate();
        long limit = 10;
        int attempts = 50;
        ExecutorService pool = Executors.newFixedThreadPool(20);
        try {
            AtomicInteger accepted = new AtomicInteger();
            AtomicInteger rejected = new AtomicInteger();
            var tasks =
                    IntStream.range(0, attempts)
                            .<Callable<Void>>mapToObj(
                                    i ->
                                            () -> {
                                                try {
                                                    repository.reserve(userId, "MAILCHIMP", "P1", limit);
                                                    accepted.incrementAndGet();
                                                } catch (UsageLimitExceededException e) {
                                                    rejected.incrementAndGet();
                                                }
                                                return null;
                                            })
                            .toList();
            List<Future<Void>> futures = pool.invokeAll(tasks);
            for (Future<Void> f : futures) {
                f.get();
            }

            assertThat(accepted.get()).isEqualTo(limit);
            assertThat(rejected.get()).isEqualTo(attempts - limit);
            assertThat(repository.getUsed(userId, "MAILCHIMP", "P1")).isEqualTo(limit);
        } finally {
            pool.shutdown();
        }
    }
}
