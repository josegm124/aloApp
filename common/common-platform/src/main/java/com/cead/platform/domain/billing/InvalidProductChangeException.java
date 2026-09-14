package com.cead.platform.domain.billing;

/**
 * Thrown by {@code ManageSubscriptionProductsUseCase} for a change that doesn't make sense against
 * the subscription's current product set: adding a product already active, removing one that
 * isn't, or adding an individual product while FULL_BUNDLE is already active (redundant - FULL_BUNDLE
 * already grants it; switch away from the bundle first if an individual-only mix is wanted).
 */
public class InvalidProductChangeException extends RuntimeException {

    private final String reason;

    public InvalidProductChangeException(String reason) {
        super(reason);
        this.reason = reason;
    }

    public String reason() {
        return reason;
    }
}
