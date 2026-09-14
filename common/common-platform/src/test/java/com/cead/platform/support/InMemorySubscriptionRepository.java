package com.cead.platform.support;

import com.cead.platform.domain.billing.Subscription;
import com.cead.platform.domain.billing.SubscriptionRepository;
import com.cead.platform.domain.user.UserId;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Unit-test-only double. Never used in production. */
public class InMemorySubscriptionRepository implements SubscriptionRepository {

    private final Map<String, Subscription> byUserId = new ConcurrentHashMap<>();

    @Override
    public void save(Subscription subscription) {
        byUserId.put(subscription.userId().value(), subscription);
    }

    @Override
    public Optional<Subscription> find(UserId userId) {
        return Optional.ofNullable(byUserId.get(userId.value()));
    }
}
