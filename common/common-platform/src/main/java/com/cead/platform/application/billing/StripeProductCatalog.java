package com.cead.platform.application.billing;

import com.cead.platform.domain.billing.BillingProductNotSupportedException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The single backend-authoritative mapping between aloApp's product codes and their real Stripe
 * Price ids (never trust a client-supplied price or amount - C1). Price ids are account-specific
 * runtime data created once in the Stripe Dashboard/API, so they're environment-driven, never
 * hardcoded (mirrors how the JWT signing key's real value is environment/Secrets-Manager-driven,
 * not baked into CDK).
 *
 * <p><b>{@code INDIVIDUAL_PRODUCTS} vs {@code BUNDLE_PRODUCTS} (added for GCP_TERRAFORM, extended
 * for CREATIVE_DIRECTION):</b> the original five closed V1 products had these coincide - every
 * standalone-purchasable product was also exactly what FULL_BUNDLE expanded to. GCP_TERRAFORM and
 * CREATIVE_DIRECTION both break that coincidence on purpose (a closed pricing decision: standalone
 * paid products, deliberately NOT folded into the existing $19.99 FULL_BUNDLE composition for V1).
 * {@code INDIVIDUAL_PRODUCTS} is now the wider set - every product with its own Stripe Price and
 * its own entitlement record, iterated by {@code ProcessStripeWebhookUseCase#syncEntitlements}/
 * {@code GetSubscriptionStatusUseCase} so a standalone subscription to either is actually synced/
 * reported - while {@code BUNDLE_PRODUCTS} stays exactly the original four, so
 * {@link #entitledProductsFor} for FULL_BUNDLE is unchanged byte-for-byte.
 *
 * <p>Deliberately not a Spring stereotype: its constructor takes raw Strings (price ids), which
 * Spring's component scan cannot autowire - every billing class in this package is manually wired
 * by platform-service's {@code PlatformDependencies} instead, matching how that class already
 * wires everything else for platform-service's fast, container-free Lambda cold start.
 */
public class StripeProductCatalog {

    public static final String FULL_BUNDLE = "FULL_BUNDLE";
    /** What FULL_BUNDLE expands to - frozen at the original four products, see class javadoc. */
    public static final Set<String> BUNDLE_PRODUCTS = Set.of("MAILCHIMP", "LUSHA", "GMAIL", "MEETING");
    /** Every standalone-purchasable product, including ones not part of FULL_BUNDLE - see class javadoc. */
    public static final Set<String> INDIVIDUAL_PRODUCTS =
            Set.of("MAILCHIMP", "LUSHA", "GMAIL", "MEETING", "GCP_TERRAFORM", "CREATIVE_DIRECTION");

    private final Map<String, String> priceIdByProduct;
    private final Map<String, String> productByPriceId;

    public StripeProductCatalog(
            String mailchimpPriceId,
            String lushaPriceId,
            String gmailPriceId,
            String meetingPriceId,
            String fullBundlePriceId,
            String gcpTerraformPriceId,
            String creativeDirectionPriceId) {
        this.priceIdByProduct = new HashMap<>();
        priceIdByProduct.put("MAILCHIMP", mailchimpPriceId);
        priceIdByProduct.put("LUSHA", lushaPriceId);
        priceIdByProduct.put("GMAIL", gmailPriceId);
        priceIdByProduct.put("MEETING", meetingPriceId);
        priceIdByProduct.put(FULL_BUNDLE, fullBundlePriceId);
        priceIdByProduct.put("GCP_TERRAFORM", gcpTerraformPriceId);
        priceIdByProduct.put("CREATIVE_DIRECTION", creativeDirectionPriceId);

        this.productByPriceId = new HashMap<>();
        priceIdByProduct.forEach((product, priceId) -> productByPriceId.put(priceId, product));
    }

    /** @throws BillingProductNotSupportedException if {@code product} isn't a recognized aloApp product. */
    public String priceIdFor(String product) {
        String normalized = product == null ? "" : product.trim().toUpperCase(Locale.ROOT);
        String priceId = priceIdByProduct.get(normalized);
        if (priceId == null || priceId.isBlank()) {
            throw new BillingProductNotSupportedException(product == null ? "" : product);
        }
        return priceId;
    }

    /** Empty when the price id isn't one of ours - webhook processing must skip, not fail, unrecognized items. */
    public Optional<String> productForPriceId(String priceId) {
        return Optional.ofNullable(productByPriceId.get(priceId));
    }

    /** FULL_BUNDLE expands to {@link #BUNDLE_PRODUCTS}; an individual product entitles only itself. */
    public Set<String> entitledProductsFor(String product) {
        return FULL_BUNDLE.equals(product) ? BUNDLE_PRODUCTS : Set.of(product);
    }
}
