package com.cead.platform.application.billing;

import com.cead.platform.domain.billing.SubscriptionRepository;
import com.cead.platform.domain.entitlement.EntitlementRepository;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.user.UserId;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Read-only: {@code GET /billing/subscription} (Web V1). No entitlement check - a user with no
 * subscription yet must still be able to see that, so they know to subscribe.
 */
public class GetSubscriptionStatusUseCase {

    private final SubscriptionRepository subscriptions;
    private final EntitlementRepository entitlements;

    public GetSubscriptionStatusUseCase(SubscriptionRepository subscriptions, EntitlementRepository entitlements) {
        this.subscriptions = subscriptions;
        this.entitlements = entitlements;
    }

    public SubscriptionStatusView execute(UserId userId) {
        Map<String, EntitlementStatus> entitlementMap = new LinkedHashMap<>();
        for (String product : StripeProductCatalog.INDIVIDUAL_PRODUCTS) {
            entitlementMap.put(
                    product, entitlements.find(userId, product).map(e -> e.status()).orElse(EntitlementStatus.INACTIVE));
        }
        return new SubscriptionStatusView(subscriptions.find(userId).orElse(null), entitlementMap);
    }
}
