package com.cead.platform.domain.entitlement;

import com.cead.platform.domain.user.UserId;
import java.util.Optional;

/** Outbound port for entitlement lookups, keyed by (userId, product). */
public interface EntitlementRepository {

    Optional<Entitlement> find(UserId userId, String product);
}
