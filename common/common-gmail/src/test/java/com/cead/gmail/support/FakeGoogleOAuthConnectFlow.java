package com.cead.gmail.support;

import com.cead.gmail.application.port.GoogleOAuthConnectFlow;
import com.cead.gmail.domain.GmailReauthorizationRequiredException;
import com.cead.gmail.domain.GoogleOAuthTokens;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/** Unit-test-only double. Never used in production. */
public class FakeGoogleOAuthConnectFlow implements GoogleOAuthConnectFlow {

    private final Clock clock;
    public final Map<String, GoogleOAuthTokens> tokensByAuthorizationCode = new HashMap<>();
    public boolean rejectAllRefreshes;
    public String lastRefreshedToken;

    public FakeGoogleOAuthConnectFlow(Clock clock) {
        this.clock = clock;
    }

    @Override
    public String buildAuthorizationUrl(String state) {
        return "https://accounts.google.com/o/oauth2/v2/auth?state=" + state;
    }

    @Override
    public GoogleOAuthTokens exchangeAuthorizationCode(String authorizationCode) {
        GoogleOAuthTokens tokens = tokensByAuthorizationCode.get(authorizationCode);
        if (tokens == null) {
            throw new GmailReauthorizationRequiredException("fake: unknown authorization code");
        }
        return tokens;
    }

    @Override
    public GoogleOAuthTokens refresh(String refreshToken) {
        lastRefreshedToken = refreshToken;
        if (rejectAllRefreshes) {
            throw new GmailReauthorizationRequiredException("fake: refresh rejected");
        }
        return new GoogleOAuthTokens("refreshed-access-token", refreshToken, clock.instant().plus(Duration.ofHours(1)));
    }
}
