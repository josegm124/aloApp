package com.cead.platform.lambda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.amazonaws.services.lambda.runtime.events.APIGatewayCustomAuthorizerEvent;
import com.amazonaws.services.lambda.runtime.events.IamPolicyResponse;
import com.cead.platform.config.PlatformAuthProperties;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.infrastructure.token.JwtAccessTokenService;
import com.cead.platform.support.TestSigningKeys;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class JwtLambdaAuthorizerHandlerTest {

    private static final String METHOD_ARN = "arn:aws:execute-api:us-east-1:123456789012:abc123/prod/POST/mailchimp/export";

    private static APIGatewayCustomAuthorizerEvent eventWithHeader(String header) {
        APIGatewayCustomAuthorizerEvent event = new APIGatewayCustomAuthorizerEvent();
        event.setAuthorizationToken(header);
        event.setMethodArn(METHOD_ARN);
        return event;
    }

    @Test
    void validTokenIsAuthorizedWithTheCorrectUserId() {
        String signingKey = TestSigningKeys.generate();
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
        JwtAccessTokenService accessTokenService =
                new JwtAccessTokenService(
                        Clock.fixed(t0, ZoneOffset.UTC),
                        new PlatformAuthProperties(Duration.ofMinutes(15), Duration.ofDays(30), signingKey));
        UserId userId = UserId.generate();
        String jwt = accessTokenService.issue(userId);

        JwtLambdaAuthorizerHandler handler = new JwtLambdaAuthorizerHandler(accessTokenService);
        IamPolicyResponse response = handler.handleRequest(eventWithHeader("Bearer " + jwt), null);

        assertThat(response.getPrincipalId()).isEqualTo(userId.value());
        assertThat(response.getContext()).containsEntry("userId", userId.value());
        assertThat(response.getPolicyDocument()).isNotNull();
    }

    @Test
    void expiredTokenIsDenied() {
        String signingKey = TestSigningKeys.generate();
        Instant t0 = Instant.parse("2026-01-01T00:00:00Z");
        PlatformAuthProperties properties =
                new PlatformAuthProperties(Duration.ofMinutes(15), Duration.ofDays(30), signingKey);
        JwtAccessTokenService issuer = new JwtAccessTokenService(Clock.fixed(t0, ZoneOffset.UTC), properties);
        String jwt = issuer.issue(UserId.generate());

        JwtAccessTokenService laterValidator =
                new JwtAccessTokenService(Clock.fixed(t0.plusSeconds(3600), ZoneOffset.UTC), properties);
        JwtLambdaAuthorizerHandler handler = new JwtLambdaAuthorizerHandler(laterValidator);

        assertThatThrownBy(() -> handler.handleRequest(eventWithHeader("Bearer " + jwt), null))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void malformedTokenIsDenied() {
        JwtAccessTokenService accessTokenService =
                new JwtAccessTokenService(
                        Clock.systemUTC(),
                        new PlatformAuthProperties(null, null, TestSigningKeys.generate()));
        JwtLambdaAuthorizerHandler handler = new JwtLambdaAuthorizerHandler(accessTokenService);

        assertThatThrownBy(() -> handler.handleRequest(eventWithHeader("Bearer not-a-jwt"), null))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void invalidSignatureIsDenied() {
        PlatformAuthProperties properties = new PlatformAuthProperties(null, null, TestSigningKeys.generate());
        JwtAccessTokenService issuer = new JwtAccessTokenService(Clock.systemUTC(), properties);
        String jwt = issuer.issue(UserId.generate());

        JwtAccessTokenService differentKeyValidator =
                new JwtAccessTokenService(
                        Clock.systemUTC(), new PlatformAuthProperties(null, null, TestSigningKeys.generate()));
        JwtLambdaAuthorizerHandler handler = new JwtLambdaAuthorizerHandler(differentKeyValidator);

        assertThatThrownBy(() -> handler.handleRequest(eventWithHeader("Bearer " + jwt), null))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void missingAuthorizationHeaderIsDenied() {
        JwtAccessTokenService accessTokenService =
                new JwtAccessTokenService(
                        Clock.systemUTC(), new PlatformAuthProperties(null, null, TestSigningKeys.generate()));
        JwtLambdaAuthorizerHandler handler = new JwtLambdaAuthorizerHandler(accessTokenService);

        assertThatThrownBy(() -> handler.handleRequest(eventWithHeader(null), null))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void wrongAuthSchemeIsDenied() {
        JwtAccessTokenService accessTokenService =
                new JwtAccessTokenService(
                        Clock.systemUTC(), new PlatformAuthProperties(null, null, TestSigningKeys.generate()));
        String jwt = accessTokenService.issue(UserId.generate());
        JwtLambdaAuthorizerHandler handler = new JwtLambdaAuthorizerHandler(accessTokenService);

        assertThatThrownBy(() -> handler.handleRequest(eventWithHeader("Basic " + jwt), null))
                .isInstanceOf(RuntimeException.class);
    }
}
