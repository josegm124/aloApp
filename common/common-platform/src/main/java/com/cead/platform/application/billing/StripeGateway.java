package com.cead.platform.application.billing;

import com.cead.platform.domain.user.UserId;
import com.stripe.model.Event;
import java.util.Optional;
import java.util.Set;

/**
 * Outbound port to Stripe. {@code infrastructure/billing}'s real implementation is the only place
 * that ever makes a live Stripe API call - every use case in this package depends on this
 * interface, never on {@code com.stripe.net.*} directly, so unit tests exercise real business
 * logic (idempotency, entitlement sync, bundle-exclusivity rules) against a fake, never a live
 * Stripe sandbox.
 *
 * <p><b>Deliberate exception to this module's "no vendor SDK in domain/application" rule</b>
 * (see {@code infrastructure.aws}'s equivalent isolation of the AWS SDK): this port's return and
 * parameter types include {@code com.stripe.model.Event} rather than a hand-rolled parallel DTO.
 * Unlike {@code SecretStore}/{@code IntegrationMetadataRepository}, which genuinely abstract over
 * multiple real providers already in this codebase, Stripe billing has exactly one provider in
 * scope - interpreting a webhook Event's specific nested shape (subscription items, prices,
 * statuses) *is* the business logic here, not swappable infrastructure. A full parallel DTO
 * hierarchy for a single-provider integration would be exactly the unnecessary abstraction this
 * project's own conventions warn against. The signature-verification call itself
 * ({@code Webhook.constructEvent}) still lives only in {@code infrastructure.billing}.
 */
public interface StripeGateway {

    /**
     * Idempotent: returns the existing Stripe Customer id for this user if one is already known,
     * or creates one - stamped with {@code metadata: {aloapp_user_id: userId}} so every later
     * webhook event referencing this customer can resolve back to a userId without a DynamoDB
     * reverse-index (see {@link #resolveUserIdForCustomer}).
     */
    String ensureCustomer(UserId userId, String email);

    /** Reads the {@code aloapp_user_id} metadata stamped by {@link #ensureCustomer} - empty if the customer is unrecognized (never ours). */
    Optional<UserId> resolveUserIdForCustomer(String stripeCustomerId);

    /**
     * {@code clientReferenceId} is stamped onto the Stripe Checkout Session so a
     * {@code checkout.session.completed} webhook event can resolve back to this user directly from
     * the event payload - callers always pass the userId.
     */
    CheckoutSessionInfo createCheckoutSession(
            String customerId, String priceId, String successUrl, String cancelUrl, String clientReferenceId);

    /** @return the Customer Portal URL the caller should redirect the browser to. */
    String createPortalSession(String customerId, String returnUrl);

    /**
     * Reconciles a subscription's items to exactly {@code desiredPriceIds} in one atomic Stripe
     * API call (adds missing items, removes items no longer wanted) - never partial-failure-prone
     * sequential add/remove calls.
     */
    void reconcileSubscriptionItems(String subscriptionId, Set<String> desiredPriceIds);

    /** @throws com.stripe.exception.SignatureVerificationException if the signature is invalid - never processed as if genuine. */
    Event verifyAndParseWebhook(String payload, String signatureHeader, String webhookSigningSecret);
}
