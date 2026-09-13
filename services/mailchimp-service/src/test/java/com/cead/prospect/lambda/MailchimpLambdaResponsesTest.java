package com.cead.prospect.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.prospect.exception.SecretNotFoundException;
import org.junit.jupiter.api.Test;

/** Unit-tests the error-mapping in isolation - no use case, no Spring, no Mailchimp call needed. */
class MailchimpLambdaResponsesTest {

    @Test
    void missingIntegrationMapsTo409() {
        APIGatewayProxyResponseEvent response =
                MailchimpLambdaResponses.mapException(
                        new SecretNotFoundException("Mailchimp is not configured for this user.", "detail"), null);

        assertThat(response.getStatusCode()).isEqualTo(409);
        assertThat(response.getBody()).contains("INTEGRATION_NOT_CONFIGURED").contains("\"success\":false");
    }

    @Test
    void successEnvelopeCarriesTheGivenExecutionId() {
        APIGatewayProxyResponseEvent response =
                MailchimpLambdaResponses.success("data", null, java.util.List.of(), "exec_123");

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"executionId\":\"exec_123\"").contains("\"success\":true");
    }
}
