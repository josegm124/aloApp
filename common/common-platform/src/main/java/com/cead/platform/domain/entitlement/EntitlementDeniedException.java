package com.cead.platform.domain.entitlement;

/** Thrown when a user does not have active access to a product. Fail-closed on every path. */
public class EntitlementDeniedException extends RuntimeException {

    private final String product;

    public EntitlementDeniedException(String product) {
        super("No active entitlement for product '" + product + "'.");
        this.product = product;
    }

    public String product() {
        return product;
    }
}
