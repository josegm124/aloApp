package com.cead.platform.application.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.setup.InvalidSetupSessionException;
import com.cead.platform.domain.setup.SetupSession;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryIntegrationMetadataRepository;
import com.cead.platform.support.InMemorySecretStore;
import com.cead.platform.support.InMemorySetupSessionRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CompleteIntegrationSetupUseCaseTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-14T00:00:00Z"), ZoneOffset.UTC);
    private static final String REAL_CREDENTIAL_VALUE = "test-double-mailchimp-api-key-never-a-real-one";

    private InMemorySetupSessionRepository sessions;
    private InMemoryIntegrationMetadataRepository integrations;
    private InMemorySecretStore secrets;
    private CompleteIntegrationSetupUseCase useCase;

    @BeforeEach
    void setUp() {
        sessions = new InMemorySetupSessionRepository(CLOCK);
        integrations = new InMemoryIntegrationMetadataRepository();
        secrets = new InMemorySecretStore();
        useCase = new CompleteIntegrationSetupUseCase(sessions, integrations, secrets);
    }

    @Test
    void redeemingAValidTokenStoresTheCredentialAndActivatesTheIntegration() {
        UserId userId = UserId.generate();
        String rawToken = seedSession(userId, "MAILCHIMP");

        IntegrationSetupCompleted result = useCase.execute("mailchimp", rawToken, REAL_CREDENTIAL_VALUE);

        assertThat(result.userId()).isEqualTo(userId);
        assertThat(result.provider()).isEqualTo("MAILCHIMP");

        IntegrationMetadata metadata = integrations.find(userId, "MAILCHIMP").orElseThrow();
        assertThat(metadata.status()).isEqualTo(IntegrationStatus.ACTIVE);
        assertThat(metadata.secretRef()).isEqualTo("aloapp/users/" + userId.value() + "/mailchimp");
        assertThat(secrets.retrieve(metadata.secretRef())).isEqualTo(REAL_CREDENTIAL_VALUE);
        // The DynamoDB-persisted record (IntegrationMetadata) has no field capable of carrying the
        // credential at all - this asserts that guarantee holds on the actual object, not just by
        // construction, so a future field addition to the record would be caught here.
        assertThat(metadata.toString()).doesNotContain(REAL_CREDENTIAL_VALUE);
    }

    @Test
    void credentialValueNeverAppearsOnTheResult() {
        UserId userId = UserId.generate();
        String rawToken = seedSession(userId, "LUSHA");

        IntegrationSetupCompleted result = useCase.execute("lusha", rawToken, REAL_CREDENTIAL_VALUE);

        assertThat(result.toString()).doesNotContain(REAL_CREDENTIAL_VALUE);
    }

    @Test
    void tokenIsSingleUse() {
        UserId userId = UserId.generate();
        String rawToken = seedSession(userId, "LUSHA");

        useCase.execute("lusha", rawToken, REAL_CREDENTIAL_VALUE);

        assertThatThrownBy(() -> useCase.execute("lusha", rawToken, "a-second-different-value"))
                .isInstanceOf(InvalidSetupSessionException.class);
    }

    @Test
    void expiredTokenIsRejected() {
        UserId userId = UserId.generate();
        SetupToken.Generated token = SetupToken.generate();
        sessions.save(new SetupSession(token.tokenHash(), userId, "MAILCHIMP", CLOCK.instant().minusSeconds(1)));

        assertThatThrownBy(() -> useCase.execute("mailchimp", token.rawToken(), REAL_CREDENTIAL_VALUE))
                .isInstanceOf(InvalidSetupSessionException.class);
        assertThat(integrations.find(userId, "MAILCHIMP")).isEmpty();
    }

    @Test
    void unknownTokenIsRejected() {
        assertThatThrownBy(() -> useCase.execute("mailchimp", "never-issued-token", REAL_CREDENTIAL_VALUE))
                .isInstanceOf(InvalidSetupSessionException.class);
    }

    @Test
    void wrongProviderInTheRequestIsRejectedEvenWithAnOtherwiseValidToken() {
        UserId userId = UserId.generate();
        String rawToken = seedSession(userId, "MAILCHIMP"); // minted for Mailchimp

        assertThatThrownBy(() -> useCase.execute("lusha", rawToken, REAL_CREDENTIAL_VALUE))
                .isInstanceOf(InvalidSetupSessionException.class);
        // The mismatch still burns the token - a second attempt (even with the right provider) fails too.
        assertThatThrownBy(() -> useCase.execute("mailchimp", rawToken, REAL_CREDENTIAL_VALUE))
                .isInstanceOf(InvalidSetupSessionException.class);
        assertThat(integrations.find(userId, "LUSHA")).isEmpty();
        assertThat(integrations.find(userId, "MAILCHIMP")).isEmpty();
    }

    @Test
    void oneUsersTokenCanOnlyEverResolveToThatSameUsersSession() {
        UserId userA = UserId.generate();
        UserId userB = UserId.generate();
        String tokenA = seedSession(userA, "MAILCHIMP");
        String tokenB = seedSession(userB, "MAILCHIMP");

        useCase.execute("mailchimp", tokenA, "credential-for-user-a");
        useCase.execute("mailchimp", tokenB, "credential-for-user-b");

        assertThat(secrets.retrieve(integrations.find(userA, "MAILCHIMP").orElseThrow().secretRef()))
                .isEqualTo("credential-for-user-a");
        assertThat(secrets.retrieve(integrations.find(userB, "MAILCHIMP").orElseThrow().secretRef()))
                .isEqualTo("credential-for-user-b");
    }

    private String seedSession(UserId userId, String provider) {
        SetupToken.Generated token = SetupToken.generate();
        sessions.save(new SetupSession(token.tokenHash(), userId, provider, CLOCK.instant().plusSeconds(600)));
        return token.rawToken();
    }
}
