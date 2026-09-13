package com.cead.platform.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.auth.RegisterUserCommand;
import org.junit.jupiter.api.Test;

class LoginLambdaHandlerTest {

    private final LambdaTestFixtures fixtures = new LambdaTestFixtures();
    private final LoginLambdaHandler handler = new LoginLambdaHandler(fixtures.loginUseCase);

    @Test
    void validLoginReturns200WithTokens() {
        fixtures.registerUserUseCase.execute(
                new RegisterUserCommand("user@example.com", "correct-password", "User"));

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(
                        LambdaTestFixtures.eventWithBody(
                                "{\"email\":\"user@example.com\",\"password\":\"correct-password\"}"),
                        null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("accessToken").contains("refreshToken");
    }

    @Test
    void wrongPasswordReturns401() {
        fixtures.registerUserUseCase.execute(
                new RegisterUserCommand("user@example.com", "correct-password", "User"));

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(
                        LambdaTestFixtures.eventWithBody(
                                "{\"email\":\"user@example.com\",\"password\":\"wrong-password\"}"),
                        null);

        assertThat(response.getStatusCode()).isEqualTo(401);
        assertThat(response.getBody()).contains("INVALID_CREDENTIALS");
    }
}
