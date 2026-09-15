package com.cead.platform.infrastructure.billing;

import com.cead.platform.application.billing.CheckoutSessionInfo;
import com.cead.platform.application.billing.StripeGateway;
import com.cead.platform.domain.billing.InvalidWebhookSignatureException;
import com.cead.platform.domain.billing.StripeApiException;
import com.cead.platform.domain.user.UserId;
import com.stripe.StripeClient;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.Customer;
import com.stripe.model.Event;
import com.stripe.model.Subscription;
import com.stripe.model.SubscriptionItem;
import com.stripe.model.billingportal.Session;
import com.stripe.param.CustomerCreateParams;
import com.stripe.param.SubscriptionUpdateParams;
import com.stripe.param.billingportal.SessionCreateParams;
import com.stripe.param.checkout.SessionCreateParams.LineItem;
import com.stripe.param.checkout.SessionCreateParams.Mode;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Real {@link StripeGateway} - the only class in this project that makes a live Stripe API call.
 * Uses a {@link StripeClient} instance (never the deprecated global {@code Stripe.apiKey} pattern
 * - security.md/stripe-best-practices).
 */
public class StripeApiGateway implements StripeGateway {

    private static final String METADATA_USER_ID_KEY = "aloapp_user_id";

    private final StripeClient client;

    public StripeApiGateway(StripeClient client) {
        this.client = client;
    }

    @Override
    public String ensureCustomer(UserId userId, String email) {
        // Callers only ever invoke this when no Subscription record exists yet for the user
        // (CreateCheckoutSessionUseCase) - this project's own SubscriptionRepository is the source
        // of truth for "does this user already have a Stripe Customer", so this always creates a
        // fresh one rather than searching Stripe (the Search API has indexing lag and would be the
        // wrong tool for an exact-match lookup we can already answer locally).
        CustomerCreateParams params =
                CustomerCreateParams.builder().setEmail(email).putMetadata(METADATA_USER_ID_KEY, userId.value()).build();
        try {
            return client.v1().customers().create(params).getId();
        } catch (StripeException e) {
            throw new StripeApiException("Failed to create Stripe customer", e);
        }
    }

    @Override
    public Optional<UserId> resolveUserIdForCustomer(String stripeCustomerId) {
        try {
            Customer customer = client.v1().customers().retrieve(stripeCustomerId);
            Map<String, String> metadata = customer.getMetadata();
            String userId = metadata == null ? null : metadata.get(METADATA_USER_ID_KEY);
            return (userId == null || userId.isBlank()) ? Optional.empty() : Optional.of(new UserId(userId));
        } catch (StripeException e) {
            throw new StripeApiException("Failed to retrieve Stripe customer", e);
        }
    }

    @Override
    public CheckoutSessionInfo createCheckoutSession(
            String customerId, String priceId, String successUrl, String cancelUrl, String clientReferenceId) {
        com.stripe.param.checkout.SessionCreateParams params =
                com.stripe.param.checkout.SessionCreateParams.builder()
                        .setMode(Mode.SUBSCRIPTION)
                        .setCustomer(customerId)
                        .setClientReferenceId(clientReferenceId)
                        // Deliberately no payment_method_types - dynamic payment methods
                        // (stripe-best-practices: never pass this parameter).
                        .addLineItem(LineItem.builder().setPrice(priceId).setQuantity(1L).build())
                        .setSuccessUrl(successUrl)
                        .setCancelUrl(cancelUrl)
                        .build();
        try {
            com.stripe.model.checkout.Session session = client.v1().checkout().sessions().create(params);
            return new CheckoutSessionInfo(session.getId(), session.getUrl());
        } catch (StripeException e) {
            throw new StripeApiException("Failed to create Stripe Checkout Session", e);
        }
    }

    @Override
    public String createPortalSession(String customerId, String returnUrl) {
        SessionCreateParams params = SessionCreateParams.builder().setCustomer(customerId).setReturnUrl(returnUrl).build();
        try {
            Session session = client.v1().billingPortal().sessions().create(params);
            return session.getUrl();
        } catch (StripeException e) {
            throw new StripeApiException("Failed to create Stripe Billing Portal session", e);
        }
    }

    @Override
    public void reconcileSubscriptionItems(String subscriptionId, Set<String> desiredPriceIds) {
        try {
            Subscription subscription = client.v1().subscriptions().retrieve(subscriptionId);
            Set<String> currentPriceIds = new HashSet<>();
            SubscriptionUpdateParams.Builder update = SubscriptionUpdateParams.builder();

            for (SubscriptionItem item : subscription.getItems().getData()) {
                String currentPriceId = item.getPrice().getId();
                currentPriceIds.add(currentPriceId);
                if (!desiredPriceIds.contains(currentPriceId)) {
                    update.addItem(SubscriptionUpdateParams.Item.builder().setId(item.getId()).setDeleted(true).build());
                }
            }
            for (String desiredPriceId : desiredPriceIds) {
                if (!currentPriceIds.contains(desiredPriceId)) {
                    update.addItem(SubscriptionUpdateParams.Item.builder().setPrice(desiredPriceId).build());
                }
            }

            client.v1().subscriptions().update(subscriptionId, update.build());
        } catch (StripeException e) {
            throw new StripeApiException("Failed to reconcile Stripe subscription items", e);
        }
    }

    @Override
    public Event verifyAndParseWebhook(String payload, String signatureHeader, String webhookSigningSecret) {
        try {
            return client.constructEvent(payload, signatureHeader, webhookSigningSecret);
        } catch (SignatureVerificationException e) {
            throw new InvalidWebhookSignatureException(e);
        }
    }
}
