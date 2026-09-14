package com.cead.platform.domain.billing;

import com.cead.platform.domain.user.UserId;
import java.util.Optional;

/** Outbound port for subscription state - one row per user, keyed by userId. */
public interface SubscriptionRepository {

    void save(Subscription subscription);

    Optional<Subscription> find(UserId userId);
}
