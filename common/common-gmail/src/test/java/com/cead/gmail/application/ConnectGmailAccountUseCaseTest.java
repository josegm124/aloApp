package com.cead.gmail.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.gmail.support.FakeGoogleOAuthConnectFlow;
import com.cead.gmail.support.InMemoryOAuthStateRepository;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class ConnectGmailAccountUseCaseTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-13T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryOAuthStateRepository stateRepository = new InMemoryOAuthStateRepository(clock);
    private final FakeGoogleOAuthConnectFlow oauthFlow = new FakeGoogleOAuthConnectFlow(clock);
    private final ConnectGmailAccountUseCase useCase = new ConnectGmailAccountUseCase(stateRepository, oauthFlow, clock);

    @Test
    void startingAConnectAssociatesTheGeneratedStateWithTheCorrectUser() {
        UserId userId = UserId.generate();

        ConnectGmailAccountResult result = useCase.execute(userId);

        assertThat(result.authorizationUrl()).contains(result.state());
        assertThat(stateRepository.consume(result.state())).contains(userId);
    }

    @Test
    void eachCallGeneratesADifferentState() {
        UserId userId = UserId.generate();

        ConnectGmailAccountResult first = useCase.execute(userId);
        ConnectGmailAccountResult second = useCase.execute(userId);

        assertThat(first.state()).isNotEqualTo(second.state());
    }
}
