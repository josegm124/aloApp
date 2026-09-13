package com.cead.gmail.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.gmail.domain.ConnectedGmailAccount;
import com.cead.gmail.domain.GmailIntegrationId;
import com.cead.gmail.domain.GmailReauthorizationRequiredException;
import com.cead.gmail.domain.GoogleOAuthTokens;
import com.cead.gmail.support.FakeGoogleOAuthConnectFlow;
import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryIntegrationMetadataRepository;
import com.cead.platform.support.InMemorySecretStore;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class GmailAccessTokenResolverTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-13T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryIntegrationMetadataRepository integrations = new InMemoryIntegrationMetadataRepository();
    private final InMemorySecretStore secrets = new InMemorySecretStore();
    private final FakeGoogleOAuthConnectFlow oauthFlow = new FakeGoogleOAuthConnectFlow(clock);
    private final GmailAccessTokenResolver resolver =
            new GmailAccessTokenResolver(integrations, secrets, oauthFlow, clock);

    private ConnectedGmailAccount connect(UserId userId, String email, GoogleOAuthTokens tokens) {
        String integrationId = GmailIntegrationId.forEmail(email);
        String secretRef = "aloapp/users/" + userId.value() + "/gmail/" + email;
        secrets.store(secretRef, GoogleOAuthTokensCodec.serialize(tokens));
        integrations.save(new IntegrationMetadata(userId, integrationId, "GMAIL", email, secretRef, IntegrationStatus.ACTIVE));
        return new ConnectedGmailAccount(userId, integrationId, email, IntegrationStatus.ACTIVE);
    }

    @Test
    void validAccessTokenIsReusedWithoutRefreshing() {
        UserId userId = UserId.generate();
        var account = connect(userId, "a@example.com", new GoogleOAuthTokens("valid-token", "refresh", clock.instant().plus(Duration.ofHours(1))));

        assertThat(resolver.resolveAccessToken(account)).isEqualTo("valid-token");
        assertThat(oauthFlow.lastRefreshedToken).isNull();
    }

    @Test
    void expiredAccessTokenIsTransparentlyRefreshedAndPersisted() {
        UserId userId = UserId.generate();
        var account = connect(userId, "a@example.com", new GoogleOAuthTokens("expired-token", "refresh-abc", clock.instant().minusSeconds(1)));

        String accessToken = resolver.resolveAccessToken(account);

        assertThat(accessToken).isEqualTo("refreshed-access-token");
        assertThat(oauthFlow.lastRefreshedToken).isEqualTo("refresh-abc");
        String secretRef = "aloapp/users/" + userId.value() + "/gmail/a@example.com";
        assertThat(GoogleOAuthTokensCodec.deserialize(secrets.retrieve(secretRef)).accessToken()).isEqualTo("refreshed-access-token");
    }

    @Test
    void revokedRefreshTokenSurfacesAsReauthorizationRequired() {
        UserId userId = UserId.generate();
        var account = connect(userId, "a@example.com", new GoogleOAuthTokens("expired-token", "revoked", clock.instant().minusSeconds(1)));
        oauthFlow.rejectAllRefreshes = true;

        assertThatThrownBy(() -> resolver.resolveAccessToken(account)).isInstanceOf(GmailReauthorizationRequiredException.class);
    }
}
