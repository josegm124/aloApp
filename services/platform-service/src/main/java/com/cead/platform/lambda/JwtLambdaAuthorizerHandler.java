package com.cead.platform.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayCustomAuthorizerEvent;
import com.amazonaws.services.lambda.runtime.events.IamPolicyResponse;
import com.cead.platform.domain.token.AccessTokenClaims;
import com.cead.platform.domain.token.AccessTokenService;
import com.cead.platform.domain.token.InvalidAccessTokenException;
import java.util.List;
import java.util.Map;

/**
 * API Gateway TOKEN Lambda Authorizer (D2/D2a, final): validates the access JWT's signature and
 * expiration and resolves the canonical userId - nothing else. Never resolves or caches
 * entitlement/subscription state; that stays a downstream application responsibility (F003+).
 * Authorizer response caching is disabled at the CDK/API Gateway level (cache TTL = 0), so this
 * handler runs on every request - there is no cached-decision staleness risk to guard against here.
 *
 * <p>Any failure (missing header, wrong scheme, expired/malformed/bad-signature token) denies by
 * throwing - API Gateway's own convention for a TOKEN authorizer maps a thrown exception to a 401,
 * the correct response for "not authenticated" (as opposed to a policy-level Deny, which is 403,
 * "authenticated but forbidden" - not this handler's concern at all).
 */
public class JwtLambdaAuthorizerHandler
        implements RequestHandler<APIGatewayCustomAuthorizerEvent, IamPolicyResponse> {

    private static final String BEARER_PREFIX = "Bearer ";

    private final AccessTokenService accessTokenService;

    public JwtLambdaAuthorizerHandler() {
        this(new PlatformDependencies().accessTokenService);
    }

    JwtLambdaAuthorizerHandler(AccessTokenService accessTokenService) {
        this.accessTokenService = accessTokenService;
    }

    @Override
    public IamPolicyResponse handleRequest(APIGatewayCustomAuthorizerEvent event, Context context) {
        String header = event.getAuthorizationToken();
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            throw new RuntimeException("Unauthorized");
        }
        String jwt = header.substring(BEARER_PREFIX.length()).trim();

        AccessTokenClaims claims;
        try {
            claims = accessTokenService.validate(jwt);
        } catch (InvalidAccessTokenException e) {
            throw new RuntimeException("Unauthorized");
        }

        String userId = claims.userId().value();
        return IamPolicyResponse.builder()
                .withPrincipalId(userId)
                .withPolicyDocument(
                        IamPolicyResponse.PolicyDocument.builder()
                                .withVersion(IamPolicyResponse.VERSION_2012_10_17)
                                .withStatement(List.of(IamPolicyResponse.allowStatement(event.getMethodArn())))
                                .build())
                .withContext(Map.of("userId", userId))
                .build();
    }
}
