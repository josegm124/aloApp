package com.cead.prospect.lambda;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;

/** Reads the canonical userId the Lambda Authorizer already resolved and propagated. */
final class LushaAuthorizerContext {

    private LushaAuthorizerContext() {}

    static String userId(APIGatewayProxyRequestEvent event) {
        Object userId =
                event.getRequestContext() == null || event.getRequestContext().getAuthorizer() == null
                        ? null
                        : event.getRequestContext().getAuthorizer().get("userId");
        if (userId == null) {
            // Should be unreachable once the TokenAuthorizer is attached to this route - failing
            // loudly here is safer than silently proceeding with no known caller.
            throw new IllegalStateException("No authenticated userId in the request context.");
        }
        return userId.toString();
    }
}
