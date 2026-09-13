package com.cead.platform.domain.entitlement;

import com.cead.platform.domain.user.UserId;

/**
 * Minimal F003 shape: just enough to answer "does this user have access to this product." The
 * full Stripe-driven subscription/bundle synchronization lifecycle is explicitly deferred - this
 * record and its repository are not it, only the smallest piece a vertical slice needs now.
 */
public record Entitlement(UserId userId, String product, EntitlementStatus status) {}
