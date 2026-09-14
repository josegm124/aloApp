package com.cead.platform.application.setup;

import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.domain.setup.SetupSession;
import com.cead.platform.domain.setup.SetupSessionRepository;
import com.cead.platform.domain.setup.UnsupportedSetupProviderException;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Stage 4 B1/B3: mints a short-lived, single-use setup token for a supported provider, bound to
 * the calling user - the credential itself never passes through here or through the MCP/LLM layer
 * that triggered it, only a link does.
 *
 * <p>Requires an active entitlement for the requested product first (matching the production
 * acceptance flow's own ordering - Entitlement ACTIVE -&gt; My Tools -&gt; Connect integration -
 * see EPCC_PLAN.md's Stage 4/J), so this reuses the same {@link EntitlementChecker} every product
 * Lambda already checks, not a new authorization concept.
 */
@Service
public class CreateIntegrationSetupSessionUseCase {

    /** Gmail deliberately excluded - it keeps its own OAuth connect flow (Stage 4 B7). */
    private static final Set<String> SUPPORTED_PROVIDERS = Set.of("MAILCHIMP", "LUSHA");

    private static final Duration SETUP_TOKEN_TTL = Duration.ofMinutes(10);

    private final SetupSessionRepository repository;
    private final EntitlementChecker entitlementChecker;
    private final Clock clock;

    public CreateIntegrationSetupSessionUseCase(
            SetupSessionRepository repository, EntitlementChecker entitlementChecker, Clock clock) {
        this.repository = repository;
        this.entitlementChecker = entitlementChecker;
        this.clock = clock;
    }

    public SetupSessionCreated execute(UserId userId, String provider) {
        String normalized = provider == null ? "" : provider.trim().toUpperCase(Locale.ROOT);
        if (!SUPPORTED_PROVIDERS.contains(normalized)) {
            throw new UnsupportedSetupProviderException(provider == null ? "" : provider);
        }
        entitlementChecker.requireAccess(userId, normalized);

        SetupToken.Generated token = SetupToken.generate();
        Instant expiresAt = clock.instant().plus(SETUP_TOKEN_TTL);
        repository.save(new SetupSession(token.tokenHash(), userId, normalized, expiresAt));

        return new SetupSessionCreated(normalized, token.rawToken(), expiresAt);
    }
}
