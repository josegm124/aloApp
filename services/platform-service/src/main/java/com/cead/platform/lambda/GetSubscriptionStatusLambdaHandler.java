package com.cead.platform.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.api.dto.SubscriptionStatusResponse;
import com.cead.platform.application.billing.GetSubscriptionStatusUseCase;
import com.cead.platform.application.billing.SubscriptionStatusView;
import com.cead.platform.domain.user.UserId;

/**
 * {@code GET /billing/subscription} (Web V1) - read-only, protected by the TokenAuthorizer, no
 * entitlement check (a user with no subscription yet must still be able to see that, so they know
 * to subscribe - same reasoning as {@code CreateCheckoutSessionLambdaHandler}).
 */
public class GetSubscriptionStatusLambdaHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private final GetSubscriptionStatusUseCase useCase;

    public GetSubscriptionStatusLambdaHandler() {
        this(new PlatformDependencies().getSubscriptionStatusUseCase);
    }

    GetSubscriptionStatusLambdaHandler(GetSubscriptionStatusUseCase useCase) {
        this.useCase = useCase;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        try {
            UserId userId = new UserId(AuthorizerContext.userId(event));
            SubscriptionStatusView view = useCase.execute(userId);
            return LambdaResponses.ok(SubscriptionStatusResponse.from(view));
        } catch (RuntimeException e) {
            return LambdaResponses.mapException(e);
        }
    }
}
