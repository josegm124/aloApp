package com.cead.platform.domain.billing;

import com.cead.platform.domain.user.UserId;
import java.time.Instant;
import java.util.Set;

/**
 * One Stripe Subscription per aloApp user (C1-C6), tracking every product code (e.g. "MAILCHIMP",
 * "FULL_BUNDLE") currently active as a Subscription Item. {@code stripeSubscriptionId} is null
 * before the user's first completed checkout - {@code stripeCustomerId} alone is created earlier
 * (at first checkout attempt) so the same Customer is reused across retries.
 *
 * <p>{@code products} is the authoritative source {@link com.cead.platform.application.entitlement.EntitlementChecker}-
 * backing rows are synchronized from - never edited directly, only ever replaced wholesale by
 * {@code ProcessStripeWebhookUseCase} reacting to a real Stripe event.
 */
public record Subscription(
        UserId userId,
        String stripeCustomerId,
        String stripeSubscriptionId,
        SubscriptionStatus status,
        Set<String> products,
        Instant currentPeriodEnd,
        Instant updatedAt) {}
