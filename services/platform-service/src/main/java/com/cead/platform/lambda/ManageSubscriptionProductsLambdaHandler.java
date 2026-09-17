package com.cead.platform.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.api.dto.ManageProductRequest;
import com.cead.platform.application.billing.ManageSubscriptionProductsUseCase;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.audit.LambdaAudit;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * {@code POST /billing/products} - adds, removes, or switches to the bundle on an EXISTING Stripe
 * Subscription (a payment method is already on file, so no new Checkout is needed - see
 * {@link ManageSubscriptionProductsUseCase}'s javadoc). Protected by the TokenAuthorizer.
 */
public class ManageSubscriptionProductsLambdaHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private final ManageSubscriptionProductsUseCase useCase;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public ManageSubscriptionProductsLambdaHandler() {
        this(new PlatformDependencies());
    }

    private ManageSubscriptionProductsLambdaHandler(PlatformDependencies dependencies) {
        this(dependencies.manageSubscriptionProductsUseCase, dependencies.auditRepository, Clock.systemUTC());
    }

    ManageSubscriptionProductsLambdaHandler(ManageSubscriptionProductsUseCase useCase, AuditRepository auditRepository, Clock clock) {
        this.useCase = useCase;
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
        String action = "manage_products";
        try {
            userIdValue = AuthorizerContext.userId(event);
            UserId userId = new UserId(userIdValue);

            ManageProductRequest request = LambdaJson.MAPPER.readValue(event.getBody(), ManageProductRequest.class);
            ManageSubscriptionProductsUseCase.Action parsedAction = parseAction(request.action());
            action = "manage_products_" + parsedAction.name().toLowerCase(Locale.ROOT);

            useCase.execute(userId, request.product(), parsedAction);

            success = true;
            return LambdaResponses.ok(Map.of("status", "reconciling"));
        } catch (RuntimeException e) {
            errorCode = LambdaResponses.errorCodeFor(e);
            return LambdaResponses.mapException(e);
        } catch (Exception e) {
            errorCode = "VALIDATION_ERROR";
            return LambdaResponses.error(400, "VALIDATION_ERROR", "Malformed request body.");
        } finally {
            if (userIdValue != null) {
                auditRepository.record(LambdaAudit.of(userIdValue, executionId, "BILLING", action, success, errorCode, startedAt, clock));
            }
        }
    }

    private static ManageSubscriptionProductsUseCase.Action parseAction(String action) {
        if (action == null) {
            throw new IllegalArgumentException("action is required (\"add\" or \"remove\").");
        }
        return switch (action.trim().toLowerCase(Locale.ROOT)) {
            case "add" -> ManageSubscriptionProductsUseCase.Action.ADD;
            case "remove" -> ManageSubscriptionProductsUseCase.Action.REMOVE;
            default -> throw new IllegalArgumentException("action must be \"add\" or \"remove\", got: " + action);
        };
    }
}
