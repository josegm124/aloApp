package com.cead.platform.domain.billing;

import java.time.Instant;

/**
 * Idempotency guard for Stripe webhook delivery (C4 - a repeated eventId must never double-apply
 * an entitlement change). Backed by a DynamoDB conditional write in production (atomic, safe under
 * concurrent duplicate deliveries) - never a read-then-write check.
 */
public interface StripeEventRepository {

    /**
     * Atomically records {@code eventId} as processed.
     *
     * @return true if this call is the first time this eventId was claimed (the caller should
     *     proceed to apply the event); false if it was already claimed by an earlier call (the
     *     caller must skip processing - this is a duplicate delivery, not an error).
     */
    boolean claim(String eventId, Instant expiresAt);
}
