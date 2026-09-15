package com.cead.platform.application.billing;

import com.cead.platform.domain.billing.Subscription;
import com.cead.platform.domain.billing.SubscriptionAlreadyExistsException;
import com.cead.platform.domain.billing.SubscriptionRepository;
import com.cead.platform.domain.billing.SubscriptionStatus;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.util.Optional;
import java.util.Set;

/**
 * Stage/Block C2: a Checkout Session always creates a brand-new Stripe Subscription, so this use
 * case refuses (C1: {@link SubscriptionAlreadyExistsException}) once the user already has one -
 * adding/removing/switching products on an existing subscription is
 * {@link ManageSubscriptionProductsUseCase}'s job instead, which needs no new Checkout since a
 * payment method is already on file.
 *
 * <p>Never trusts a client-supplied price or amount (C1) - {@code product} is validated against
 * {@link StripeProductCatalog}'s closed five-product allow-list and the real Price id is resolved
 * entirely server-side.
 */
public class CreateCheckoutSessionUseCase {

    private final SubscriptionRepository subscriptions;
    private final StripeGateway stripeGateway;
    private final StripeProductCatalog catalog;
    private final Clock clock;

    public CreateCheckoutSessionUseCase(
            SubscriptionRepository subscriptions, StripeGateway stripeGateway, StripeProductCatalog catalog, Clock clock) {
        this.subscriptions = subscriptions;
        this.stripeGateway = stripeGateway;
        this.catalog = catalog;
        this.clock = clock;
    }

    public CheckoutSessionInfo execute(UserId userId, String email, String product, String successUrl, String cancelUrl) {
        String priceId = catalog.priceIdFor(product);

        Optional<Subscription> existing = subscriptions.find(userId);
        if (existing.isPresent() && existing.get().stripeSubscriptionId() != null) {
            throw new SubscriptionAlreadyExistsException();
        }

        String customerId = existing.map(Subscription::stripeCustomerId).orElseGet(() -> stripeGateway.ensureCustomer(userId, email));
        if (existing.isEmpty()) {
            // Persist the Customer id immediately, before checkout even completes, so a retried
            // checkout attempt (e.g. the user abandons the first Checkout Session) reuses the same
            // Stripe Customer instead of creating a duplicate.
            subscriptions.save(new Subscription(userId, customerId, null, SubscriptionStatus.INACTIVE, Set.of(), null, clock.instant()));
        }

        return stripeGateway.createCheckoutSession(customerId, priceId, successUrl, cancelUrl, userId.value());
    }
}
