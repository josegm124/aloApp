package com.cead.platform.domain.billing;

/** Mirrors the Stripe Subscription statuses this project actually distinguishes (C5). */
public enum SubscriptionStatus {
    ACTIVE,
    PAST_DUE,
    CANCELED,
    INACTIVE
}
