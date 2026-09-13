package com.cead.platform.domain.integration;

import com.cead.platform.domain.user.UserId;

/**
 * A reference to a provider credential, never the credential itself. {@code secretRef} names
 * where the actual secret value lives (Secrets Manager, F002's {@code SecretStore}) - this record
 * and its DynamoDB representation must never carry an API key, OAuth token, or password.
 *
 * <p>{@code provider} is a plain string, not an enum: this module knows nothing about Mailchimp,
 * Lusha, or Gmail specifically (D4) - it just needs to key a record by (userId, provider).
 */
public record IntegrationMetadata(UserId userId, String provider, String secretRef, IntegrationStatus status) {}
