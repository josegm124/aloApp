package com.cead.gmail.lambda;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import java.util.Map;

/** Small, shared query-string/path-parameter parsing helpers - not business logic, just event plumbing. */
final class GmailLambdaRequests {

    private static final int DEFAULT_LIMIT = 25;
    private static final int MAX_LIMIT = 200;

    private GmailLambdaRequests() {}

    static String queryParam(APIGatewayProxyRequestEvent event, String name) {
        Map<String, String> params = event.getQueryStringParameters();
        return params == null ? null : params.get(name);
    }

    static String pathParam(APIGatewayProxyRequestEvent event, String name) {
        Map<String, String> params = event.getPathParameters();
        return params == null ? null : params.get(name);
    }

    static Boolean booleanQueryParam(APIGatewayProxyRequestEvent event, String name) {
        String value = queryParam(event, name);
        if (value == null || value.isBlank()) {
            return null;
        }
        return Boolean.parseBoolean(value);
    }

    static int limitQueryParam(APIGatewayProxyRequestEvent event) {
        String value = queryParam(event, "limit");
        if (value == null || value.isBlank()) {
            return DEFAULT_LIMIT;
        }
        try {
            int limit = Integer.parseInt(value.trim());
            if (limit <= 0) {
                throw new MalformedRequestException("limit must be a positive integer.");
            }
            return Math.min(limit, MAX_LIMIT);
        } catch (NumberFormatException e) {
            throw new MalformedRequestException("limit must be a positive integer.");
        }
    }
}
