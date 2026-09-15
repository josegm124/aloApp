package com.cead.platform.application.billing;

import com.cead.platform.domain.billing.SubscriptionNotFoundException;
import com.cead.platform.domain.billing.SubscriptionRepository;
import com.cead.platform.domain.user.UserId;

/** Stripe-hosted self-service subscription management (cancel, payment method, invoices) - never built manually, per Stripe's own recommendation. */
public class CreatePortalSessionUseCase {

    private final SubscriptionRepository subscriptions;
    private final StripeGateway stripeGateway;
    private final AllowedRedirectOrigins allowedRedirectOrigins;

    public CreatePortalSessionUseCase(
            SubscriptionRepository subscriptions, StripeGateway stripeGateway, AllowedRedirectOrigins allowedRedirectOrigins) {
        this.subscriptions = subscriptions;
        this.stripeGateway = stripeGateway;
        this.allowedRedirectOrigins = allowedRedirectOrigins;
    }

    public String execute(UserId userId, String returnUrl) {
        allowedRedirectOrigins.require(returnUrl);
        String customerId =
                subscriptions
                        .find(userId)
                        .map(s -> s.stripeCustomerId())
                        .orElseThrow(SubscriptionNotFoundException::new);
        return stripeGateway.createPortalSession(customerId, returnUrl);
    }
}
