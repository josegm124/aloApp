package com.cead.platform.support;

import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementRepository;
import com.cead.platform.domain.user.UserId;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Unit-test-only double. Never used in production. */
public class InMemoryEntitlementRepository implements EntitlementRepository {

    private final Map<String, Entitlement> byKey = new ConcurrentHashMap<>();

    @Override
    public void save(Entitlement entitlement) {
        byKey.put(key(entitlement.userId(), entitlement.product()), entitlement);
    }

    @Override
    public Optional<Entitlement> find(UserId userId, String product) {
        return Optional.ofNullable(byKey.get(key(userId, product)));
    }

    private String key(UserId userId, String product) {
        return userId.value() + "#" + product;
    }
}
