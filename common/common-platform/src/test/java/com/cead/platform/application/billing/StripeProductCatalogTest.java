package com.cead.platform.application.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.domain.billing.BillingProductNotSupportedException;
import org.junit.jupiter.api.Test;

class StripeProductCatalogTest {

    private final StripeProductCatalog catalog =
            new StripeProductCatalog("price_mailchimp", "price_lusha", "price_gmail", "price_meeting", "price_bundle");

    @Test
    void resolvesEachOfTheFiveClosedProductsCaseInsensitively() {
        assertThat(catalog.priceIdFor("mailchimp")).isEqualTo("price_mailchimp");
        assertThat(catalog.priceIdFor("LUSHA")).isEqualTo("price_lusha");
        assertThat(catalog.priceIdFor("Gmail")).isEqualTo("price_gmail");
        assertThat(catalog.priceIdFor("MEETING")).isEqualTo("price_meeting");
        assertThat(catalog.priceIdFor("full_bundle")).isEqualTo("price_bundle");
    }

    @Test
    void rejectsAnUnknownProduct() {
        assertThatThrownBy(() -> catalog.priceIdFor("enterprise")).isInstanceOf(BillingProductNotSupportedException.class);
        assertThatThrownBy(() -> catalog.priceIdFor(null)).isInstanceOf(BillingProductNotSupportedException.class);
    }

    @Test
    void reverseLookupFindsTheProductForAKnownPriceIdAndIsEmptyForAnUnknownOne() {
        assertThat(catalog.productForPriceId("price_lusha")).contains("LUSHA");
        assertThat(catalog.productForPriceId("price_never_configured")).isEmpty();
    }

    @Test
    void fullBundleExpandsToEveryIndividualProductButAnIndividualProductEntitlesOnlyItself() {
        assertThat(catalog.entitledProductsFor(StripeProductCatalog.FULL_BUNDLE)).isEqualTo(StripeProductCatalog.INDIVIDUAL_PRODUCTS);
        assertThat(catalog.entitledProductsFor("MAILCHIMP")).containsExactly("MAILCHIMP");
    }
}
