package com.cead.platform.application.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementDeniedException;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.setup.SetupSession;
import com.cead.platform.domain.setup.UnsupportedSetupProviderException;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryEntitlementRepository;
import com.cead.platform.support.InMemorySetupSessionRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CreateIntegrationSetupSessionUseCaseTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-14T00:00:00Z"), ZoneOffset.UTC);

    private InMemorySetupSessionRepository sessions;
    private InMemoryEntitlementRepository entitlements;
    private CreateIntegrationSetupSessionUseCase useCase;

    @BeforeEach
    void setUp() {
        sessions = new InMemorySetupSessionRepository(CLOCK);
        entitlements = new InMemoryEntitlementRepository();
        useCase = new CreateIntegrationSetupSessionUseCase(sessions, new EntitlementChecker(entitlements), CLOCK);
    }

    @Test
    void authenticatedEntitledUserCanCreateASetupSession() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));

        SetupSessionCreated created = useCase.execute(userId, "mailchimp");

        assertThat(created.provider()).isEqualTo("MAILCHIMP");
        assertThat(created.rawToken()).isNotBlank();
        assertThat(created.expiresAt()).isEqualTo(CLOCK.instant().plusSeconds(600));
    }

    @Test
    void missingEntitlementIsRejected() {
        UserId userId = UserId.generate();
        // No entitlement seeded at all.

        assertThatThrownBy(() -> useCase.execute(userId, "mailchimp"))
                .isInstanceOf(EntitlementDeniedException.class);
    }

    @Test
    void inactiveEntitlementIsRejectedTheSameAsMissing() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "LUSHA", EntitlementStatus.INACTIVE));

        assertThatThrownBy(() -> useCase.execute(userId, "lusha")).isInstanceOf(EntitlementDeniedException.class);
    }

    @Test
    void wrongOrUnsupportedProviderIsRejectedBeforeAnyEntitlementCheck() {
        UserId userId = UserId.generate();
        // Gmail deliberately unsupported here (Stage 4 B7) even with an active entitlement.
        entitlements.save(new Entitlement(userId, "GMAIL", EntitlementStatus.ACTIVE));

        assertThatThrownBy(() -> useCase.execute(userId, "gmail"))
                .isInstanceOf(UnsupportedSetupProviderException.class);
        assertThatThrownBy(() -> useCase.execute(userId, "not-a-real-provider"))
                .isInstanceOf(UnsupportedSetupProviderException.class);
    }

    @Test
    void rawTokenIsNeverPersistedOnlyItsHash() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "LUSHA", EntitlementStatus.ACTIVE));

        SetupSessionCreated created = useCase.execute(userId, "lusha");

        // The repository's only lookup key is the hash - the raw token itself must not resolve to
        // anything if (hypothetically) looked up directly as if it were a hash.
        assertThat(sessions.peek(created.rawToken())).isEmpty();

        String tokenHash = SetupToken.hash(created.rawToken());
        SetupSession stored = sessions.peek(tokenHash).orElseThrow();
        assertThat(stored.userId()).isEqualTo(userId);
        assertThat(stored.provider()).isEqualTo("LUSHA");
    }
}
