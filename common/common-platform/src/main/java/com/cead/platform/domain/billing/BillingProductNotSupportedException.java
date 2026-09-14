package com.cead.platform.domain.billing;

/** Thrown when a product code isn't one of the five closed V1 products (MAILCHIMP/LUSHA/GMAIL/MEETING/FULL_BUNDLE). */
public class BillingProductNotSupportedException extends RuntimeException {

    private final String product;

    public BillingProductNotSupportedException(String product) {
        super("Product '" + product + "' is not a supported billing product.");
        this.product = product;
    }

    public String product() {
        return product;
    }
}
