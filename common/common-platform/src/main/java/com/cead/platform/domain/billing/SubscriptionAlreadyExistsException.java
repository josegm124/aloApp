package com.cead.platform.domain.billing;

/**
 * Thrown by {@code CreateCheckoutSessionUseCase} when the user already has a Stripe Subscription -
 * Checkout Sessions create new subscriptions, they cannot add an item to an existing one. Adding,
 * removing, or switching products on an existing subscription goes through
 * {@code ManageSubscriptionProductsUseCase} instead, which needs no new Checkout (the payment
 * method is already on file).
 */
public class SubscriptionAlreadyExistsException extends RuntimeException {

    public SubscriptionAlreadyExistsException() {
        super("An active subscription already exists - use the manage-products endpoint instead of checkout.");
    }
}
