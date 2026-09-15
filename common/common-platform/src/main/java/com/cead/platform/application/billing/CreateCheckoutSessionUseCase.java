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
 * case refuses (C1: {@link SubscriptionAlreadyExistsException}) once the user already has a
 * *live* one (status {@code ACTIVE} or {@code PAST_DUE}) - adding/removing/switching products on
 * an existing subscription is {@link ManageSubscriptionProductsUseCase}'s job instead, which
 * needs no new Checkout since a payment method is already on file.
 *
 * <p>Real bug found and fixed during Web V1's first live use: this used to refuse whenever
 * {@code stripeSubscriptionId() != null}, which never gets cleared on cancellation - a churned
 * user (status {@code CANCELED}) or one whose first payment never completed (status
 * {@code INACTIVE} with a Stripe subscription id already assigned, e.g. Stripe's own
 * {@code incomplete}/{@code incomplete_expired} states) was permanently blocked from ever
 * subscribing again, with no other path back in ({@link ManageSubscriptionProductsUseCase} would
 * try to reconcile items on a subscription Stripe itself has already ended). Fixed by keying the
 * refusal on subscription *status*, not merely on whether an id was ever assigned.
 *
 * <p>Never trusts a client-supplied price or amount (C1) - {@code product} is validated against
 * {@link StripeProductCatalog}'s closed five-product allow-list and the real Price id is resolved
 * entirely server-side.
 */
public class CreateCheckoutSessionUseCase {

    private final SubscriptionRepository subscriptions;
    private final StripeGateway stripeGateway;
    private final StripeProductCatalog catalog;
    private final AllowedRedirectOrigins allowedRedirectOrigins;
    private final Clock clock;

    public CreateCheckoutSessionUseCase(
            SubscriptionRepository subscriptions,
            StripeGateway stripeGateway,
            StripeProductCatalog catalog,
            AllowedRedirectOrigins allowedRedirectOrigins,
            Clock clock) {
        this.subscriptions = subscriptions;
        this.stripeGateway = stripeGateway;
        this.catalog = catalog;
        this.allowedRedirectOrigins = allowedRedirectOrigins;
        this.clock = clock;
    }

    public CheckoutSessionInfo execute(UserId userId, String email, String product, String successUrl, String cancelUrl) {
        allowedRedirectOrigins.require(successUrl);
        allowedRedirectOrigins.require(cancelUrl);
        String priceId = catalog.priceIdFor(product);

        Optional<Subscription> existing = subscriptions.find(userId);
        if (existing.isPresent() && isLive(existing.get().status())) {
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

    private boolean isLive(SubscriptionStatus status) {
        return status == SubscriptionStatus.ACTIVE || status == SubscriptionStatus.PAST_DUE;
    }
}
