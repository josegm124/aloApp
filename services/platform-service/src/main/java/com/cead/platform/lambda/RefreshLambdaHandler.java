package com.cead.platform.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.api.dto.RefreshRequest;
import com.cead.platform.api.dto.TokenResponse;
import com.cead.platform.application.auth.RefreshCommand;
import com.cead.platform.application.auth.RefreshUseCase;
import com.cead.platform.application.auth.TokenPair;

/**
 * Thin Lambda entry point for {@code POST /refresh} - public at the API Gateway boundary (D2),
 * but the use case underneath still validates the presented refresh token against server-side
 * state exactly as in F001. See {@link RegisterLambdaHandler} javadoc.
 */
public class RefreshLambdaHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private final RefreshUseCase refreshUseCase;

    public RefreshLambdaHandler() {
        this(new PlatformDependencies().refreshUseCase);
    }

    RefreshLambdaHandler(RefreshUseCase refreshUseCase) {
        this.refreshUseCase = refreshUseCase;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        try {
            RefreshRequest request = LambdaJson.MAPPER.readValue(event.getBody(), RefreshRequest.class);
            TokenPair pair = refreshUseCase.execute(new RefreshCommand(request.refreshToken()));
            return LambdaResponses.ok(TokenResponse.from(pair));
        } catch (RuntimeException e) {
            return LambdaResponses.mapException(e);
        } catch (Exception e) {
            return LambdaResponses.error(400, "VALIDATION_ERROR", "Malformed request body.");
        }
    }
}
