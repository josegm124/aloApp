package com.cead.prospect.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.audit.LambdaAudit;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.response.ProviderUsageInfo;
import com.cead.prospect.application.lusha.saas.LushaQuote;
import com.cead.prospect.application.lusha.saas.QuoteContactRevealUseCase;
import com.cead.prospect.saas.CurrentLushaUser;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * F005 reference vertical slice: {@code POST /lusha/reveal/quote}, protected by the API Gateway
 * TokenAuthorizer. An aloApp-level estimate only - never performs a reveal, never spends a Lusha
 * credit. Deliberately <b>not</b> metered against aloApp's own usage quota, same reasoning as
 * {@link LushaUsageLambdaHandler} - a quote is a preview step, not the business action itself.
 * No Lusha business logic lives here - see {@link QuoteContactRevealUseCase}, reused unchanged.
 */
public class LushaRevealQuoteLambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "LUSHA";

    private final QuoteContactRevealUseCase useCase;
    private final EntitlementChecker entitlementChecker;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public LushaRevealQuoteLambdaHandler() {
        this(
                LushaLambdaContext.bean(QuoteContactRevealUseCase.class),
                LushaLambdaContext.bean(EntitlementChecker.class),
                LushaLambdaContext.bean(AuditRepository.class),
                LushaLambdaContext.bean("platformClock", Clock.class));
    }

    LushaRevealQuoteLambdaHandler(
            QuoteContactRevealUseCase useCase,
            EntitlementChecker entitlementChecker,
            AuditRepository auditRepository,
            Clock clock) {
        this.useCase = useCase;
        this.entitlementChecker = entitlementChecker;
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
            userIdValue = LushaAuthorizerContext.userId(event);
            UserId userId = new UserId(userIdValue);
            entitlementChecker.requireAccess(userId, PRODUCT);

            LushaQuoteLambdaRequest request =
                    LushaLambdaJson.MAPPER.readValue(
                            event.getBody() == null || event.getBody().isBlank() ? "{}" : event.getBody(),
                            LushaQuoteLambdaRequest.class);

            CurrentLushaUser.set(userId.value());
            try {
                LushaQuote quote = useCase.execute(request.toCommand());
                success = true;
                List<String> requestedFields = request.requestedFields() == null ? List.of() : request.requestedFields();
                int contactCount = request.contacts() == null ? 0 : request.contacts().size();
                ProviderUsageInfo providerUsage =
                        new ProviderUsageInfo(
                                PRODUCT,
                                null,
                                null,
                                quote.creditsAvailable(),
                                (long) quote.estimatedCredits(),
                                null,
                                quote.creditsAvailableAfter(),
                                quote.creditScope().name());
                return LushaLambdaResponses.successNoUsage(
                        LushaQuoteLambdaData.from(contactCount, requestedFields, quote), providerUsage, executionId);
            } finally {
                CurrentLushaUser.clear();
            }
        } catch (RuntimeException e) {
            errorCode = LushaLambdaResponses.errorCodeFor(e);
            return LushaLambdaResponses.mapException(e, executionId);
        } catch (Exception e) {
            errorCode = LushaLambdaResponses.errorCodeFor(new MalformedRequestException(e));
            return LushaLambdaResponses.mapException(new MalformedRequestException(e), executionId);
        } finally {
            if (userIdValue != null) {
                auditRepository.record(
                        LambdaAudit.of(userIdValue, executionId, PRODUCT, "quote_contact_reveal", success, errorCode, startedAt, clock));
            }
        }
    }
}
