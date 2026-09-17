package com.cead.platform.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.api.dto.CheckoutSessionRequest;
import com.cead.platform.api.dto.CheckoutSessionResponse;
import com.cead.platform.application.billing.CheckoutSessionInfo;
import com.cead.platform.application.billing.CreateCheckoutSessionUseCase;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.audit.LambdaAudit;
import com.cead.platform.domain.user.User;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.domain.user.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * {@code POST /billing/checkout} (C2), protected by the API Gateway TokenAuthorizer - JWT only, no
 * entitlement check, since a successful checkout is precisely what grants one. Never trusts a
 * client-supplied price or amount (C1): {@code product} is validated and resolved to a real Stripe
 * Price id entirely server-side, inside {@link CreateCheckoutSessionUseCase}.
 */
public class CreateCheckoutSessionLambdaHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String ACTION = "create_checkout_session";

    private final CreateCheckoutSessionUseCase useCase;
    private final UserRepository userRepository;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public CreateCheckoutSessionLambdaHandler() {
        this(new PlatformDependencies());
    }

    private CreateCheckoutSessionLambdaHandler(PlatformDependencies dependencies) {
        this(dependencies.createCheckoutSessionUseCase, dependencies.userRepository, dependencies.auditRepository, Clock.systemUTC());
    }

    CreateCheckoutSessionLambdaHandler(
            CreateCheckoutSessionUseCase useCase, UserRepository userRepository, AuditRepository auditRepository, Clock clock) {
        this.useCase = useCase;
        this.userRepository = userRepository;
        this.auditRepository = auditRepository;
        this.clock = clock;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        Instant startedAt = clock.instant();
        String userIdValue = null;
        String executionId = "exec_" + UUID.randomUUID();
        boolean success = false;
        String errorCode = null;
        try {
            userIdValue = AuthorizerContext.userId(event);
            UserId userId = new UserId(userIdValue);
            User user = userRepository.findById(userId).orElseThrow(() -> new IllegalStateException("Authenticated user not found."));

            CheckoutSessionRequest request = LambdaJson.MAPPER.readValue(event.getBody(), CheckoutSessionRequest.class);
            CheckoutSessionInfo info =
                    useCase.execute(userId, user.email(), request.product(), request.successUrl(), request.cancelUrl());

            success = true;
            return LambdaResponses.ok(new CheckoutSessionResponse(info.url()));
        } catch (RuntimeException e) {
            errorCode = LambdaResponses.errorCodeFor(e);
            return LambdaResponses.mapException(e);
        } catch (Exception e) {
            errorCode = "VALIDATION_ERROR";
            return LambdaResponses.error(400, "VALIDATION_ERROR", "Malformed request body.");
        } finally {
            if (userIdValue != null) {
                auditRepository.record(LambdaAudit.of(userIdValue, executionId, "BILLING", ACTION, success, errorCode, startedAt, clock));
            }
        }
    }
}
