package com.cead.platform.domain.billing;

/** Thrown by {@code ManageSubscriptionProductsUseCase} when the user has no Stripe Subscription yet - checkout must run first. */
public class SubscriptionNotFoundException extends RuntimeException {

    public SubscriptionNotFoundException() {
        super("No active subscription for this user - use the checkout endpoint first.");
    }
}
