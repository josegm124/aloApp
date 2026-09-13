package com.cead.platform.support;

import com.cead.platform.domain.usage.UsageCounterRepository;
import com.cead.platform.domain.user.UserId;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Unit-test-only double. Never used in production. */
public class InMemoryUsageCounterRepository implements UsageCounterRepository {

    private final Map<String, AtomicLong> counters = new ConcurrentHashMap<>();

    @Override
    public long getUsed(UserId userId, String product, String period) {
        AtomicLong counter = counters.get(key(userId, product, period));
        return counter == null ? 0L : counter.get();
    }

    @Override
    public long incrementAndGet(UserId userId, String product, String period) {
        return counters.computeIfAbsent(key(userId, product, period), k -> new AtomicLong()).incrementAndGet();
    }

    private String key(UserId userId, String product, String period) {
        return userId.value() + "#" + product + "#" + period;
    }
}
