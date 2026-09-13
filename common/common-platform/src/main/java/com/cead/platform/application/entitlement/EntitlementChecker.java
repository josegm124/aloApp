package com.cead.platform.application.entitlement;

import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementDeniedException;
import com.cead.platform.domain.entitlement.EntitlementRepository;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.user.UserId;
import org.springframework.stereotype.Service;

/**
 * Provider-agnostic {@code hasAccess(userId, product)} contract (F003, minimal version) - reusable
 * by Lusha/Gmail/Meeting later without change. Fail-closed by construction: a missing record and
 * an {@code INACTIVE} one are indistinguishable to the caller - both simply mean no access. The
 * full Stripe/bundle subscription-synchronization lifecycle that would populate this repository is
 * explicitly deferred; this only answers the access question from whatever is already stored.
 */
@Service
public class EntitlementChecker {

    private final EntitlementRepository repository;

    public EntitlementChecker(EntitlementRepository repository) {
        this.repository = repository;
    }

    public boolean hasAccess(UserId userId, String product) {
        return repository
                .find(userId, product)
                .map(Entitlement::status)
                .map(status -> status == EntitlementStatus.ACTIVE)
                .orElse(false);
    }

    /** @throws EntitlementDeniedException if {@link #hasAccess} would return false */
    public void requireAccess(UserId userId, String product) {
        if (!hasAccess(userId, product)) {
            throw new EntitlementDeniedException(product);
        }
    }
}
