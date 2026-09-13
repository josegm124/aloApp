package com.cead.platform.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.auth.LoginCommand;
import com.cead.platform.application.auth.RegisterUserCommand;
import com.cead.platform.application.auth.TokenPair;
import org.junit.jupiter.api.Test;

class LogoutLambdaHandlerTest {

    private final LambdaTestFixtures fixtures = new LambdaTestFixtures();
    private final LogoutLambdaHandler handler = new LogoutLambdaHandler(fixtures.logoutUseCase);

    @Test
    void logoutOfAValidSessionReturns204() {
        fixtures.registerUserUseCase.execute(new RegisterUserCommand("user@example.com", "correct-password", "User"));
        TokenPair issued = fixtures.loginUseCase.execute(new LoginCommand("user@example.com", "correct-password"));

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(
                        LambdaTestFixtures.eventWithBody("{\"refreshToken\":\"" + issued.refreshToken() + "\"}"),
                        null);

        assertThat(response.getStatusCode()).isEqualTo(204);
    }

    @Test
    void unknownRefreshTokenReturns401() {
        APIGatewayProxyResponseEvent response =
                handler.handleRequest(
                        LambdaTestFixtures.eventWithBody("{\"refreshToken\":\"never-issued\"}"), null);

        assertThat(response.getStatusCode()).isEqualTo(401);
    }
}
