package com.cead.platform.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.api.dto.LogoutRequest;
import com.cead.platform.application.auth.LogoutCommand;
import com.cead.platform.application.auth.LogoutUseCase;

/**
 * Thin Lambda entry point for {@code POST /logout} - public at the API Gateway boundary (D2), but
 * still validates the presented refresh token before revoking its session, exactly as F001's
 * {@link LogoutUseCase} already does. See {@link RegisterLambdaHandler} javadoc.
 */
public class LogoutLambdaHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private final LogoutUseCase logoutUseCase;

    public LogoutLambdaHandler() {
        this(new PlatformDependencies().logoutUseCase);
    }

    LogoutLambdaHandler(LogoutUseCase logoutUseCase) {
        this.logoutUseCase = logoutUseCase;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        try {
            LogoutRequest request = LambdaJson.MAPPER.readValue(event.getBody(), LogoutRequest.class);
            logoutUseCase.execute(new LogoutCommand(request.refreshToken()));
            return LambdaResponses.noContent();
        } catch (RuntimeException e) {
            return LambdaResponses.mapException(e);
        } catch (Exception e) {
            return LambdaResponses.error(400, "VALIDATION_ERROR", "Malformed request body.");
        }
    }
}
