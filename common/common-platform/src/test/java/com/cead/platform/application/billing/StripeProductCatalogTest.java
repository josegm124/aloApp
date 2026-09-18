package com.cead.platform.application.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.domain.billing.BillingProductNotSupportedException;
import org.junit.jupiter.api.Test;

class StripeProductCatalogTest {

    private final StripeProductCatalog catalog =
            new StripeProductCatalog(
                    "price_mailchimp",
                    "price_lusha",
                    "price_gmail",
                    "price_meeting",
                    "price_bundle",
                    "price_gcp_terraform",
                    "price_creative_direction");

    @Test
    void resolvesEachOfTheSevenClosedProductsCaseInsensitively() {
        assertThat(catalog.priceIdFor("mailchimp")).isEqualTo("price_mailchimp");
        assertThat(catalog.priceIdFor("LUSHA")).isEqualTo("price_lusha");
        assertThat(catalog.priceIdFor("Gmail")).isEqualTo("price_gmail");
        assertThat(catalog.priceIdFor("MEETING")).isEqualTo("price_meeting");
        assertThat(catalog.priceIdFor("full_bundle")).isEqualTo("price_bundle");
        assertThat(catalog.priceIdFor("gcp_terraform")).isEqualTo("price_gcp_terraform");
        assertThat(catalog.priceIdFor("creative_direction")).isEqualTo("price_creative_direction");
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
    void fullBundleExpandsToTheFourBundleProductsButAnIndividualProductEntitlesOnlyItself() {
        assertThat(catalog.entitledProductsFor(StripeProductCatalog.FULL_BUNDLE)).isEqualTo(StripeProductCatalog.BUNDLE_PRODUCTS);
        assertThat(catalog.entitledProductsFor("MAILCHIMP")).containsExactly("MAILCHIMP");
    }

    @Test
    void gcpTerraformIsStandalonePurchasableButNotPartOfTheBundle() {
        assertThat(StripeProductCatalog.INDIVIDUAL_PRODUCTS).contains("GCP_TERRAFORM");
        assertThat(StripeProductCatalog.BUNDLE_PRODUCTS).doesNotContain("GCP_TERRAFORM");
        assertThat(catalog.entitledProductsFor(StripeProductCatalog.FULL_BUNDLE)).doesNotContain("GCP_TERRAFORM");
        assertThat(catalog.entitledProductsFor("GCP_TERRAFORM")).containsExactly("GCP_TERRAFORM");
    }

    @Test
    void creativeDirectionIsStandalonePurchasableButNotPartOfTheBundle() {
        assertThat(StripeProductCatalog.INDIVIDUAL_PRODUCTS).contains("CREATIVE_DIRECTION");
        assertThat(StripeProductCatalog.BUNDLE_PRODUCTS).doesNotContain("CREATIVE_DIRECTION");
        assertThat(catalog.entitledProductsFor(StripeProductCatalog.FULL_BUNDLE)).doesNotContain("CREATIVE_DIRECTION");
        assertThat(catalog.entitledProductsFor("CREATIVE_DIRECTION")).containsExactly("CREATIVE_DIRECTION");
    }
}
