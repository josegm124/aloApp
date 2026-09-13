package com.cead.platform.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.api.dto.RegisterRequest;
import com.cead.platform.api.dto.UserResponse;
import com.cead.platform.application.auth.RegisterUserCommand;
import com.cead.platform.application.auth.RegisterUserUseCase;
import com.cead.platform.domain.user.User;

/**
 * Thin Lambda entry point for {@code POST /register}: parse the event, build the existing F001
 * {@link RegisterUserCommand}, call the existing {@link RegisterUserUseCase}, map the result. No
 * business logic lives here.
 */
public class RegisterLambdaHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private final RegisterUserUseCase registerUserUseCase;

    public RegisterLambdaHandler() {
        this(new PlatformDependencies().registerUserUseCase);
    }

    RegisterLambdaHandler(RegisterUserUseCase registerUserUseCase) {
        this.registerUserUseCase = registerUserUseCase;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        try {
            RegisterRequest request = LambdaJson.MAPPER.readValue(event.getBody(), RegisterRequest.class);
            User user =
                    registerUserUseCase.execute(
                            new RegisterUserCommand(request.email(), request.password(), request.displayName()));
            return LambdaResponses.created(UserResponse.from(user));
        } catch (RuntimeException e) {
            return LambdaResponses.mapException(e);
        } catch (Exception e) {
            return LambdaResponses.error(400, "VALIDATION_ERROR", "Malformed request body.");
        }
    }
}
