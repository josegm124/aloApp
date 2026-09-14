package com.cead.platform.support;

import com.cead.platform.domain.billing.StripeEventRepository;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Unit-test-only double. Mirrors the real repository's atomic-claim semantics (never used in production). */
public class InMemoryStripeEventRepository implements StripeEventRepository {

    private final Set<String> claimed = ConcurrentHashMap.newKeySet();

    @Override
    public boolean claim(String eventId, Instant expiresAt) {
        return claimed.add(eventId);
    }
}
