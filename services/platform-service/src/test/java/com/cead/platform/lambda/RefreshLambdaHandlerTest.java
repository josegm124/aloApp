package com.cead.platform.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.auth.LoginCommand;
import com.cead.platform.application.auth.RegisterUserCommand;
import com.cead.platform.application.auth.TokenPair;
import org.junit.jupiter.api.Test;

class RefreshLambdaHandlerTest {

    private final LambdaTestFixtures fixtures = new LambdaTestFixtures();
    private final RefreshLambdaHandler handler = new RefreshLambdaHandler(fixtures.refreshUseCase);

    @Test
    void validRefreshTokenReturns200WithANewPair() {
        fixtures.registerUserUseCase.execute(new RegisterUserCommand("user@example.com", "correct-password", "User"));
        TokenPair issued = fixtures.loginUseCase.execute(new LoginCommand("user@example.com", "correct-password"));

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(
                        LambdaTestFixtures.eventWithBody(
                                "{\"refreshToken\":\"" + issued.refreshToken() + "\"}"),
                        null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("accessToken").contains("refreshToken");
    }

    @Test
    void unknownRefreshTokenReturns401() {
        APIGatewayProxyResponseEvent response =
                handler.handleRequest(
                        LambdaTestFixtures.eventWithBody("{\"refreshToken\":\"never-issued\"}"), null);

        assertThat(response.getStatusCode()).isEqualTo(401);
        assertThat(response.getBody()).contains("INVALID_REFRESH_TOKEN");
    }
}
