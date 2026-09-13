package com.cead.platform.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import org.junit.jupiter.api.Test;

class RegisterLambdaHandlerTest {

    private final LambdaTestFixtures fixtures = new LambdaTestFixtures();
    private final RegisterLambdaHandler handler = new RegisterLambdaHandler(fixtures.registerUserUseCase);

    @Test
    void registersAUserAndReturns201() {
        APIGatewayProxyResponseEvent response =
                handler.handleRequest(
                        LambdaTestFixtures.eventWithBody(
                                "{\"email\":\"new@example.com\",\"password\":\"a-long-password\",\"displayName\":\"New User\"}"),
                        null);

        assertThat(response.getStatusCode()).isEqualTo(201);
        assertThat(response.getBody()).contains("new@example.com");
    }

    @Test
    void duplicateEmailReturns409() {
        String body = "{\"email\":\"dup@example.com\",\"password\":\"a-long-password\",\"displayName\":\"Dup\"}";
        handler.handleRequest(LambdaTestFixtures.eventWithBody(body), null);

        APIGatewayProxyResponseEvent response = handler.handleRequest(LambdaTestFixtures.eventWithBody(body), null);

        assertThat(response.getStatusCode()).isEqualTo(409);
        assertThat(response.getBody()).contains("DUPLICATE_EMAIL");
    }

    @Test
    void malformedBodyReturns400() {
        APIGatewayProxyResponseEvent response =
                handler.handleRequest(LambdaTestFixtures.eventWithBody("not-json"), null);

        assertThat(response.getStatusCode()).isEqualTo(400);
        assertThat(response.getBody()).contains("VALIDATION_ERROR");
    }
}
