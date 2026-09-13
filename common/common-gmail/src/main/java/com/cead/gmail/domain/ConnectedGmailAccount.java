package com.cead.gmail.domain;

import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.user.UserId;

/**
 * A Gmail-shaped read view of one {@code com.cead.platform.domain.integration.IntegrationMetadata}
 * record (provider {@code "GMAIL"}) - never persisted directly. {@code integrationId} is the
 * repository key ({@code "GMAIL#" + normalizedEmail}); {@code email} is the display-facing
 * connected address.
 */
public record ConnectedGmailAccount(UserId userId, String integrationId, String email, IntegrationStatus status) {}
