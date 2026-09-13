package com.cead.platform.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.api.dto.LoginRequest;
import com.cead.platform.api.dto.TokenResponse;
import com.cead.platform.application.auth.LoginCommand;
import com.cead.platform.application.auth.LoginUseCase;
import com.cead.platform.application.auth.TokenPair;

/** Thin Lambda entry point for {@code POST /login} - see {@link RegisterLambdaHandler} javadoc. */
public class LoginLambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private final LoginUseCase loginUseCase;

    public LoginLambdaHandler() {
        this(new PlatformDependencies().loginUseCase);
    }

    LoginLambdaHandler(LoginUseCase loginUseCase) {
        this.loginUseCase = loginUseCase;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        try {
            LoginRequest request = LambdaJson.MAPPER.readValue(event.getBody(), LoginRequest.class);
            TokenPair pair = loginUseCase.execute(new LoginCommand(request.email(), request.password()));
            return LambdaResponses.ok(TokenResponse.from(pair));
        } catch (RuntimeException e) {
            return LambdaResponses.mapException(e);
        } catch (Exception e) {
            return LambdaResponses.error(400, "VALIDATION_ERROR", "Malformed request body.");
        }
    }
}
