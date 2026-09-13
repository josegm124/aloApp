package com.cead.gmail.application;

import com.cead.gmail.application.port.GoogleOAuthConnectFlow;
import com.cead.gmail.application.port.OAuthStateRepository;
import com.cead.platform.domain.user.UserId;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import org.springframework.stereotype.Component;

/**
 * Starts the Google OAuth connect flow for the authenticated aloApp user. The {@code state} value
 * is a fresh, single-use, cryptographically random correlation token (never derived from
 * {@code userId} itself) - it is what lets the later, unauthenticated callback map back to this
 * exact user without requiring a Bearer token on that request.
 */
@Component
public class ConnectGmailAccountUseCase {

    private static final Duration STATE_TTL = Duration.ofMinutes(10);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final OAuthStateRepository stateRepository;
    private final GoogleOAuthConnectFlow oauthFlow;
    private final Clock clock;

    public ConnectGmailAccountUseCase(
            OAuthStateRepository stateRepository, GoogleOAuthConnectFlow oauthFlow, Clock clock) {
        this.stateRepository = stateRepository;
        this.oauthFlow = oauthFlow;
        this.clock = clock;
    }

    public ConnectGmailAccountResult execute(UserId userId) {
        String state = generateState();
        stateRepository.save(state, userId, clock.instant().plus(STATE_TTL));
        String authorizationUrl = oauthFlow.buildAuthorizationUrl(state);
        return new ConnectGmailAccountResult(authorizationUrl, state);
    }

    private static String generateState() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
