package com.cead.platform.application.billing;

import com.cead.platform.domain.audit.AuditRecord;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.billing.Subscription;
import com.cead.platform.domain.billing.SubscriptionRepository;
import com.cead.platform.domain.billing.SubscriptionStatus;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementRepository;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.billing.StripeEventRepository;
import com.cead.platform.domain.user.UserId;
import com.stripe.model.Event;
import com.stripe.model.EventDataObjectDeserializer;
import com.stripe.model.Invoice;
import com.stripe.model.StripeObject;
import com.stripe.model.checkout.Session;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * C3/C4/C6: the single place subscription/entitlement state actually changes - both
 * {@link CreateCheckoutSessionUseCase} and {@link ManageSubscriptionProductsUseCase} only ever
 * kick off a Stripe-side change and wait for this handler to confirm it, matching Stripe's own
 * "drive fulfillment from webhooks" guidance. Idempotent by construction: {@link StripeEventRepository#claim}
 * is the only gate, backed by an atomic DynamoDB conditional write - a duplicate delivery (Stripe
 * retries on anything but a 2xx) is a silent no-op here, never a partial or duplicated effect.
 */
public class ProcessStripeWebhookUseCase {

    private static final Duration IDEMPOTENCY_RETENTION = Duration.ofDays(7);
    private static final String PRODUCT = "BILLING";

    private final StripeGateway stripeGateway;
    private final StripeEventRepository stripeEvents;
    private final SubscriptionRepository subscriptions;
    private final EntitlementRepository entitlements;
    private final StripeProductCatalog catalog;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public ProcessStripeWebhookUseCase(
            StripeGateway stripeGateway,
            StripeEventRepository stripeEvents,
            SubscriptionRepository subscriptions,
            EntitlementRepository entitlements,
            StripeProductCatalog catalog,
            AuditRepository auditRepository,
            Clock clock) {
        this.stripeGateway = stripeGateway;
        this.stripeEvents = stripeEvents;
        this.subscriptions = subscriptions;
        this.entitlements = entitlements;
        this.catalog = catalog;
        this.auditRepository = auditRepository;
        this.clock = clock;
    }

    public void execute(String payload, String signatureHeader, String webhookSigningSecret) {
        Instant startedAt = clock.instant();
        Event event = stripeGateway.verifyAndParseWebhook(payload, signatureHeader, webhookSigningSecret);

        boolean firstDelivery = stripeEvents.claim(event.getId(), clock.instant().plus(IDEMPOTENCY_RETENTION));
        if (!firstDelivery) {
            return; // duplicate delivery - already applied, not an error, nothing more to do
        }

        switch (event.getType()) {
            case "checkout.session.completed", "checkout.session.async_payment_succeeded" -> handleCheckoutCompleted(event, startedAt);
            case "customer.subscription.created", "customer.subscription.updated", "customer.subscription.deleted" ->
                    handleSubscriptionChanged(event, startedAt);
            // success=false here flags a business outcome (the customer's payment itself failed),
            // not a fault in our own processing - errorCode stays null, matching AuditRecord's own
            // invariant that a null errorCode is valid on either outcome, and reserving errorCode
            // for cases where OUR handling of the event is what went wrong.
            case "invoice.paid" -> audit(event, resolveUserId(event).orElse(null), true, null, startedAt);
            case "invoice.payment_failed" -> audit(event, resolveUserId(event).orElse(null), false, null, startedAt);
            default -> { /* unrecognized event types are ignored, not an error - Stripe adds new event types over time */ }
        }
    }

    private void handleCheckoutCompleted(Event event, Instant startedAt) {
        Session session = (Session) dataObject(event);
        if ("unpaid".equals(session.getPaymentStatus())) {
            // Delayed-notification payment method: the completed event can arrive before payment
            // actually clears. Do not fulfil yet - async_payment_succeeded (or a later
            // customer.subscription.updated) will follow once it does.
            return;
        }
        String clientReferenceId = session.getClientReferenceId();
        if (clientReferenceId == null || clientReferenceId.isBlank()) {
            audit(event, null, false, "STRIPE_WEBHOOK_MISSING_CLIENT_REFERENCE", startedAt);
            return;
        }
        UserId userId = new UserId(clientReferenceId);
        String stripeCustomerId = session.getCustomer();
        String stripeSubscriptionId = session.getSubscription();

        // The subscription's actual items/status come from the paired
        // customer.subscription.created event, which Stripe always sends alongside checkout
        // completion - this handler only needs to attach the subscriptionId to our record so that
        // event (keyed by customerId, not clientReferenceId) can find the right user via
        // resolveUserIdForCustomer.
        Subscription current =
                subscriptions
                        .find(userId)
                        .orElse(new Subscription(userId, stripeCustomerId, null, SubscriptionStatus.INACTIVE, Set.of(), null, clock.instant()));
        subscriptions.save(
                new Subscription(
                        userId, stripeCustomerId, stripeSubscriptionId, current.status(), current.products(), current.currentPeriodEnd(), clock.instant()));
        audit(event, userId, true, null, startedAt);
    }

    private void handleSubscriptionChanged(Event event, Instant startedAt) {
        com.stripe.model.Subscription stripeSubscription = (com.stripe.model.Subscription) dataObject(event);
        Optional<UserId> userId = stripeGateway.resolveUserIdForCustomer(stripeSubscription.getCustomer());
        if (userId.isEmpty()) {
            audit(event, null, false, "STRIPE_WEBHOOK_USER_NOT_FOUND", startedAt);
            return;
        }

        SubscriptionStatus status = mapStatus(stripeSubscription.getStatus());
        Set<String> products = new HashSet<>();
        Instant currentPeriodEnd = null;
        if (stripeSubscription.getItems() != null && stripeSubscription.getItems().getData() != null) {
            for (com.stripe.model.SubscriptionItem item : stripeSubscription.getItems().getData()) {
                catalog.productForPriceId(item.getPrice().getId()).ifPresent(products::add);
                // current_period_end lives per-item in this API version, not on the Subscription
                // itself - every item on one subscription shares the same billing cycle, so any
                // one item's value is authoritative for the whole subscription.
                if (currentPeriodEnd == null && item.getCurrentPeriodEnd() != null) {
                    currentPeriodEnd = Instant.ofEpochSecond(item.getCurrentPeriodEnd());
                }
            }
        }

        subscriptions.save(
                new Subscription(
                        userId.get(), stripeSubscription.getCustomer(), stripeSubscription.getId(), status, Set.copyOf(products), currentPeriodEnd, clock.instant()));

        syncEntitlements(userId.get(), status, products);
        audit(event, userId.get(), true, null, startedAt);
    }

    /**
     * The subscription's product set is the sole source of truth for entitlements: every one of
     * the five closed products gets ACTIVE if (a) the subscription itself is ACTIVE and (b) that
     * product is currently one of its items - INACTIVE otherwise. Idempotent to re-run (a
     * duplicate-but-claimed event can never happen per {@link StripeEventRepository}, but this
     * method is also naturally safe to call twice with the same inputs regardless).
     */
    private void syncEntitlements(UserId userId, SubscriptionStatus status, Set<String> products) {
        Set<String> entitledProducts = new HashSet<>();
        if (status == SubscriptionStatus.ACTIVE) {
            for (String product : products) {
                entitledProducts.addAll(catalog.entitledProductsFor(product));
            }
        }
        for (String product : StripeProductCatalog.INDIVIDUAL_PRODUCTS) {
            EntitlementStatus desired = entitledProducts.contains(product) ? EntitlementStatus.ACTIVE : EntitlementStatus.INACTIVE;
            entitlements.save(new Entitlement(userId, product, desired));
        }
    }

    private SubscriptionStatus mapStatus(String stripeStatus) {
        return switch (stripeStatus) {
            case "active", "trialing" -> SubscriptionStatus.ACTIVE;
            case "past_due" -> SubscriptionStatus.PAST_DUE;
            case "canceled" -> SubscriptionStatus.CANCELED;
            default -> SubscriptionStatus.INACTIVE; // unpaid, incomplete, incomplete_expired, paused
        };
    }

    private Optional<UserId> resolveUserId(Event event) {
        Invoice invoice = (Invoice) dataObject(event);
        return invoice.getCustomer() == null ? Optional.empty() : stripeGateway.resolveUserIdForCustomer(invoice.getCustomer());
    }

    private void audit(Event event, UserId userId, boolean success, String errorCode, Instant startedAt) {
        String userIdValue = userId == null ? "unknown" : userId.value();
        long durationMs = Duration.between(startedAt, clock.instant()).toMillis();
        AuditRecord record =
                success
                        ? AuditRecord.success(userIdValue, "exec_" + UUID.randomUUID(), PRODUCT, event.getType(), clock.instant(), durationMs)
                        : AuditRecord.failure(userIdValue, "exec_" + UUID.randomUUID(), PRODUCT, event.getType(), clock.instant(), durationMs, errorCode);
        auditRepository.record(record);
    }

    private StripeObject dataObject(Event event) {
        EventDataObjectDeserializer deserializer = event.getDataObjectDeserializer();
        Optional<StripeObject> object = deserializer.getObject();
        if (object.isPresent()) {
            return object.get();
        }
        try {
            return deserializer.deserializeUnsafe();
        } catch (com.stripe.exception.EventDataObjectDeserializationException e) {
            throw new IllegalStateException("Failed to deserialize Stripe event data object for event type " + event.getType(), e);
        }
    }
}
