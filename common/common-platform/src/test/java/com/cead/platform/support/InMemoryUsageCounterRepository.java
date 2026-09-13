package com.cead.platform.support;

import com.cead.platform.domain.usage.UsageCounterRepository;
import com.cead.platform.domain.usage.UsageLimitExceededException;
import com.cead.platform.domain.user.UserId;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Unit-test-only double. Never used in production. */
public class InMemoryUsageCounterRepository implements UsageCounterRepository {

    private final Map<String, AtomicLong> counters = new ConcurrentHashMap<>();

    @Override
    public long getUsed(UserId userId, String product, String periodId) {
        AtomicLong counter = counters.get(key(userId, product, periodId));
        return counter == null ? 0L : counter.get();
    }

    @Override
    public long reserve(UserId userId, String product, String periodId, long limit) {
        AtomicLong counter = counters.computeIfAbsent(key(userId, product, periodId), k -> new AtomicLong());
        while (true) {
            long current = counter.get();
            if (current >= limit) {
                throw new UsageLimitExceededException(product, periodId, limit);
            }
            long next = current + 1;
            if (counter.compareAndSet(current, next)) {
                return next;
            }
            // Another thread won the race for this slot - retry, mirroring DynamoDB's per-item
            // conditional-write semantics (a losing writer is retried by the caller, not blocked).
        }
    }

    @Override
    public void release(UserId userId, String product, String periodId) {
        AtomicLong counter = counters.get(key(userId, product, periodId));
        if (counter == null) {
            return;
        }
        while (true) {
            long current = counter.get();
            if (current <= 0) {
                return;
            }
            if (counter.compareAndSet(current, current - 1)) {
                return;
            }
        }
    }

    private String key(UserId userId, String product, String periodId) {
        return userId.value() + "#" + product + "#" + periodId;
    }
}
