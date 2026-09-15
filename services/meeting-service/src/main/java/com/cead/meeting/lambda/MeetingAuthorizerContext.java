package com.cead.meeting.lambda;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;

/**
 * Reads the canonical userId the Lambda Authorizer already resolved and propagated - the ONLY
 * source of {@code userId} every Meeting use case trusts (§8). Never read a userId from the
 * request body/path/query string instead of this.
 */
final class MeetingAuthorizerContext {

    private MeetingAuthorizerContext() {}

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
