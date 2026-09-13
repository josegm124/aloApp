package com.cead.platform.domain.integration;

import com.cead.platform.domain.user.UserId;

/**
 * A reference to a provider credential, never the credential itself. {@code secretRef} names
 * where the actual secret value lives (Secrets Manager, F002's {@code SecretStore}) - this record
 * and its DynamoDB representation must never carry an API key, OAuth token, or password.
 *
 * <p>{@code integrationId} uniquely identifies one connection for a user and is the repository's
 * lookup key. For a single-account provider (Mailchimp, Lusha) it equals {@code provider} by
 * convention (e.g. {@code "MAILCHIMP"}). For a multi-account provider (Gmail) it is a composite of
 * provider and account, e.g. {@code "GMAIL#account-a@example.com"} - {@code provider} stays a
 * separate, queryable field either way so {@code listByProvider} works the same for both shapes.
 *
 * <p>{@code accountIdentifier} is {@code null} for single-account providers; for a multi-account
 * provider it carries the normalized, human-meaningful identity within that provider (e.g. the
 * connected Gmail address) - never a secret or credential value.
 *
 * <p>{@code provider} is a plain string, not an enum: this module knows nothing about Mailchimp,
 * Lusha, or Gmail specifically (D4).
 */
public record IntegrationMetadata(
        UserId userId,
        String integrationId,
        String provider,
        String accountIdentifier,
        String secretRef,
        IntegrationStatus status) {}
