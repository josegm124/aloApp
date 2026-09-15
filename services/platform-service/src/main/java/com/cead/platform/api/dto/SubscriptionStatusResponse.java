package com.cead.platform.api.dto;

import com.cead.platform.application.billing.SubscriptionStatusView;
import com.cead.platform.domain.billing.SubscriptionStatus;
import java.time.Instant;
import java.util.Map;
import java.util.Set;

/** {@code GET /billing/subscription} response - {@code status} is "NONE" for a user who has never checked out. */
public record SubscriptionStatusResponse(
        String status, Set<String> products, Instant currentPeriodEnd, Map<String, String> entitlements) {

    public static SubscriptionStatusResponse from(SubscriptionStatusView view) {
        SubscriptionStatus status = view.subscription() == null ? null : view.subscription().status();
        Map<String, String> entitlements = new java.util.LinkedHashMap<>();
        view.entitlements().forEach((product, entitlementStatus) -> entitlements.put(product, entitlementStatus.name()));
        return new SubscriptionStatusResponse(
                status == null ? "NONE" : status.name(),
                view.subscription() == null ? Set.of() : view.subscription().products(),
                view.subscription() == null ? null : view.subscription().currentPeriodEnd(),
                entitlements);
    }
}
