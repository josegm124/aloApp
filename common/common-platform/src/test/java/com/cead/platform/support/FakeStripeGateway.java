package com.cead.platform.support;

import com.cead.platform.application.billing.CheckoutSessionInfo;
import com.cead.platform.application.billing.StripeGateway;
import com.cead.platform.domain.user.UserId;
import com.stripe.model.Event;
import com.stripe.net.ApiResource;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Unit-test-only double. Never used in production. Deserializes {@code payload} through Stripe's
 * own real Gson instance ({@link ApiResource#GSON}) exactly like the real gateway would after
 * signature verification - tests exercise real {@code com.stripe.model.*} object shapes, not a
 * hand-rolled parallel mock. Signature verification itself is not simulated here (there is no
 * secret to fake); {@code StripeApiGatewayTest} covers that with the real class and a real
 * generated signature.
 */
public class FakeStripeGateway implements StripeGateway {

    private final Map<String, UserId> userIdByCustomerId = new HashMap<>();
    private final Map<UserId, String> customerIdByUserId = new HashMap<>();
    private final Map<String, Set<String>> priceIdsBySubscriptionId = new HashMap<>();
    private final java.util.List<String> checkoutCalls = new java.util.ArrayList<>();
    private final java.util.List<String> checkoutClientReferenceIds = new java.util.ArrayList<>();
    private final AtomicInteger sequence = new AtomicInteger();

    @Override
    public String ensureCustomer(UserId userId, String email) {
        return customerIdByUserId.computeIfAbsent(
                userId,
                u -> {
                    String customerId = "cus_fake_" + sequence.incrementAndGet();
                    userIdByCustomerId.put(customerId, u);
                    return customerId;
                });
    }

    @Override
    public Optional<UserId> resolveUserIdForCustomer(String stripeCustomerId) {
        return Optional.ofNullable(userIdByCustomerId.get(stripeCustomerId));
    }

    @Override
    public CheckoutSessionInfo createCheckoutSession(
            String customerId, String priceId, String successUrl, String cancelUrl, String clientReferenceId) {
        checkoutCalls.add(customerId + ":" + priceId);
        checkoutClientReferenceIds.add(clientReferenceId);
        String id = "cs_fake_" + sequence.incrementAndGet();
        return new CheckoutSessionInfo(id, "https://checkout.stripe.com/fake/" + id);
    }

    @Override
    public String createPortalSession(String customerId, String returnUrl) {
        return "https://billing.stripe.com/fake/portal/" + customerId;
    }

    @Override
    public void reconcileSubscriptionItems(String subscriptionId, Set<String> desiredPriceIds) {
        priceIdsBySubscriptionId.put(subscriptionId, Set.copyOf(desiredPriceIds));
    }

    @Override
    public Event verifyAndParseWebhook(String payload, String signatureHeader, String webhookSigningSecret) {
        return ApiResource.GSON.fromJson(payload, Event.class);
    }

    // --- test-only inspection helpers, never part of the StripeGateway contract ---

    public java.util.List<String> checkoutCalls() {
        return java.util.List.copyOf(checkoutCalls);
    }

    public java.util.List<String> checkoutClientReferenceIds() {
        return java.util.List.copyOf(checkoutClientReferenceIds);
    }

    public Set<String> currentItemsFor(String subscriptionId) {
        return priceIdsBySubscriptionId.getOrDefault(subscriptionId, Set.of());
    }

    /** Lets a test register a customer/user link the way {@link #ensureCustomer} would, without going through checkout. */
    public void registerCustomer(UserId userId, String customerId) {
        customerIdByUserId.put(userId, customerId);
        userIdByCustomerId.put(customerId, userId);
    }
}
