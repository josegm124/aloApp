package com.cead.platform.application.billing;

import com.cead.platform.domain.billing.InvalidProductChangeException;
import com.cead.platform.domain.billing.Subscription;
import com.cead.platform.domain.billing.SubscriptionNotFoundException;
import com.cead.platform.domain.billing.SubscriptionRepository;
import com.cead.platform.domain.user.UserId;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Adds, removes, or switches-to-bundle a product on an EXISTING Stripe Subscription (a payment
 * method is already on file - no new Checkout needed). Only reconciles Stripe's own subscription
 * items; deliberately does NOT write {@link SubscriptionRepository} or grant/revoke any
 * entitlement itself - the source of truth for what actually took effect is always the
 * {@code customer.subscription.updated} webhook that follows, matching Stripe's own "drive
 * fulfillment from webhooks, not the request/response path" guidance (the same reasoning Checkout
 * fulfillment already follows).
 */
public class ManageSubscriptionProductsUseCase {

    public enum Action {
        ADD,
        REMOVE
    }

    private final SubscriptionRepository subscriptions;
    private final StripeGateway stripeGateway;
    private final StripeProductCatalog catalog;

    public ManageSubscriptionProductsUseCase(SubscriptionRepository subscriptions, StripeGateway stripeGateway, StripeProductCatalog catalog) {
        this.subscriptions = subscriptions;
        this.stripeGateway = stripeGateway;
        this.catalog = catalog;
    }

    public void execute(UserId userId, String product, Action action) {
        String normalizedProduct = productCode(product);
        catalog.priceIdFor(normalizedProduct); // validates the product code, discarding the result - re-resolved below
        Subscription subscription =
                subscriptions
                        .find(userId)
                        .filter(s -> s.stripeSubscriptionId() != null)
                        .orElseThrow(SubscriptionNotFoundException::new);

        Set<String> current = subscription.products();
        Set<String> desired = action == Action.ADD ? withAdded(current, normalizedProduct) : withRemoved(current, normalizedProduct);

        Set<String> desiredPriceIds = desired.stream().map(catalog::priceIdFor).collect(Collectors.toSet());
        stripeGateway.reconcileSubscriptionItems(subscription.stripeSubscriptionId(), desiredPriceIds);
    }

    private Set<String> withAdded(Set<String> current, String product) {
        if (current.contains(product)) {
            throw new InvalidProductChangeException(product + " is already active on this subscription.");
        }
        if (current.contains(StripeProductCatalog.FULL_BUNDLE)) {
            throw new InvalidProductChangeException(
                    "Already on FULL_BUNDLE, which already includes every product - switch away from the bundle first.");
        }
        if (StripeProductCatalog.FULL_BUNDLE.equals(product)) {
            // Switching to the bundle replaces every individual item - it's a flat-priced
            // alternative, not an add-on stacked on top of individual products.
            return Set.of(StripeProductCatalog.FULL_BUNDLE);
        }
        Set<String> desired = new HashSet<>(current);
        desired.add(product);
        return desired;
    }

    private Set<String> withRemoved(Set<String> current, String product) {
        if (!current.contains(product)) {
            throw new InvalidProductChangeException(product + " is not currently active on this subscription.");
        }
        Set<String> desired = new HashSet<>(current);
        desired.remove(product);
        return desired;
    }

    private String productCode(String product) {
        return product.trim().toUpperCase(java.util.Locale.ROOT);
    }
}
