package com.cead.platform.application.billing;

import com.cead.platform.domain.billing.Subscription;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import java.util.Map;

/** Read model for {@code GET /billing/subscription} - {@code subscription} is null for a user who has never checked out. */
public record SubscriptionStatusView(Subscription subscription, Map<String, EntitlementStatus> entitlements) {}
