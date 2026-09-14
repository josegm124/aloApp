package com.cead.platform.domain.entitlement;

import com.cead.platform.domain.user.UserId;
import java.util.Optional;

/** Outbound port for entitlement lookups, keyed by (userId, product). */
public interface EntitlementRepository {

    Optional<Entitlement> find(UserId userId, String product);

    /**
     * Upserts one entitlement row. Added for Stripe billing (C6) - subscription webhooks are the
     * only production writer; entitlement seeding before Stage 5 was a manual DynamoDB put-item,
     * never through this interface.
     */
    void save(Entitlement entitlement);
}
