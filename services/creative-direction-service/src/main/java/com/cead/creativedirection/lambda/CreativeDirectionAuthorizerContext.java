package com.cead.creativedirection.lambda;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;

/** Reads the canonical userId the Lambda Authorizer already resolved and propagated. */
final class CreativeDirectionAuthorizerContext {

    private CreativeDirectionAuthorizerContext() {}

    static String userId(APIGatewayProxyRequestEvent event) {
        Object userId =
                event.getRequestContext() == null || event.getRequestContext().getAuthorizer() == null
                        ? null
                        : event.getRequestContext().getAuthorizer().get("userId");
        if (userId == null) {
            throw new IllegalStateException("No authenticated userId in the request context.");
        }
        return userId.toString();
    }
}
