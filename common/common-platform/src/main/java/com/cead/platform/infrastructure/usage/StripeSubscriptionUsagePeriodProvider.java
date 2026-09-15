package com.cead.platform.infrastructure.usage;

import com.cead.platform.domain.billing.Subscription;
import com.cead.platform.domain.billing.SubscriptionRepository;
import com.cead.platform.domain.usage.UsagePeriod;
import com.cead.platform.domain.usage.UsagePeriodProvider;
import com.cead.platform.domain.user.UserId;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.stereotype.Component;

/**
 * Authoritative {@link UsagePeriodProvider} (closes the gap {@link com.cead.platform.domain.usage}'s
 * javadoc left open since F004A): the real per-user Stripe billing-cycle anchor, not a calendar
 * month identical for every user. Replaces the former {@code CalendarMonthUsagePeriodProvider}
 * placeholder as a drop-in Spring bean swap, exactly as that class's own javadoc anticipated - zero
 * change to {@link com.cead.platform.application.usage.UsageChecker},
 * {@link com.cead.platform.domain.usage.UsageCounterRepository}, or the DynamoDB schema (which only
 * ever stores the opaque {@code periodId} string this class produces).
 *
 * <p>{@code start} is derived as {@code end.minusMonths(1)} rather than stored separately -
 * {@link Subscription} only persists {@code currentPeriodEnd} (Stripe's per-item value, see
 * {@code ProcessStripeWebhookUseCase}), and every one of aloApp's five closed-catalog products
 * ({@link com.cead.platform.application.billing.StripeProductCatalog}) is a monthly-interval Price
 * - there is no annual/other-interval product to make this assumption wrong for V1. {@code periodId}
 * is simply {@code end}'s epoch second: stable for the whole cycle, and changes exactly when Stripe
 * rolls the subscription forward at renewal (a fresh {@code customer.subscription.updated} webhook
 * updates the stored value) - which is exactly the "lazy reset, new period key starts at zero"
 * semantics the usage-policy decision (EPCC_PLAN.md §11) already closed.
 */
@Component
public class StripeSubscriptionUsagePeriodProvider implements UsagePeriodProvider {

    private final SubscriptionRepository subscriptions;

    public StripeSubscriptionUsagePeriodProvider(SubscriptionRepository subscriptions) {
        this.subscriptions = subscriptions;
    }

    @Override
    public UsagePeriod currentPeriod(UserId userId, String product) {
        Subscription subscription =
                subscriptions
                        .find(userId)
                        .orElseThrow(
                                () -> new IllegalStateException(
                                        "No Stripe subscription found for user " + userId.value()
                                                + " - cannot determine a usage period. This should never happen for a"
                                                + " user who already passed the entitlement check, since entitlements"
                                                + " are only ever granted from a real, webhook-confirmed Subscription."));
        Instant end = subscription.currentPeriodEnd();
        if (end == null) {
            throw new IllegalStateException(
                    "Subscription for user " + userId.value()
                            + " has no confirmed currentPeriodEnd yet (checkout not yet completed) - cannot"
                            + " determine a usage period. Same reasoning as above: entitlement should never be"
                            + " ACTIVE before this is set.");
        }
        Instant start = end.atZone(ZoneOffset.UTC).minusMonths(1).toInstant();
        return new UsagePeriod(String.valueOf(end.getEpochSecond()), start, end);
    }
}
