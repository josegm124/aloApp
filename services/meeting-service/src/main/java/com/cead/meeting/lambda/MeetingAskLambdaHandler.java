package com.cead.meeting.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.meeting.application.query.AskMeetingQuestionResult;
import com.cead.meeting.application.query.AskMeetingQuestionUseCase;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.application.usage.UsageCheckResult;
import com.cead.platform.application.usage.UsageChecker;
import com.cead.platform.domain.audit.AuditRecord;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.response.UsageInfo;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * {@code POST /meeting/ask}: the one billable Meeting execution (§4 - "1 successful user question
 * that reaches the LLM"). Reserve-before-execute, release-on-failure - same F005 pattern as
 * Lusha's metered routes, so entitlement/usage/quota/config failures never consume a unit and
 * retrieval-failure-before-the-LLM also releases (§4's explicit exclusion list).
 */
public class MeetingAskLambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "MEETING";

    private final AskMeetingQuestionUseCase useCase;
    private final EntitlementChecker entitlementChecker;
    private final UsageChecker usageChecker;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public MeetingAskLambdaHandler() {
        MeetingDependencies deps = new MeetingDependencies();
        this.useCase = deps.askMeetingQuestionUseCase;
        this.entitlementChecker = deps.entitlementChecker;
        this.usageChecker = deps.usageChecker;
        this.auditRepository = deps.auditRepository;
        this.clock = deps.clock;
    }

    MeetingAskLambdaHandler(
            AskMeetingQuestionUseCase useCase,
            EntitlementChecker entitlementChecker,
            UsageChecker usageChecker,
            AuditRepository auditRepository,
            Clock clock) {
        this.useCase = useCase;
        this.entitlementChecker = entitlementChecker;
        this.usageChecker = usageChecker;
        this.auditRepository = auditRepository;
        this.clock = clock;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        String userIdValue = null;
        String executionId = "exec_" + UUID.randomUUID();
        boolean success = false;
        UsageCheckResult usage = null;
        try {
            userIdValue = MeetingAuthorizerContext.userId(event);
            UserId userId = new UserId(userIdValue);
            entitlementChecker.requireAccess(userId, PRODUCT);
            usage = usageChecker.reserve(userId, PRODUCT);

            MeetingAskLambdaRequest request = MeetingLambdaJson.MAPPER.readValue(event.getBody(), MeetingAskLambdaRequest.class);
            AskMeetingQuestionResult result = useCase.execute(userId.value(), request.question());

            success = true;
            List<String> warnings = usage.warning() ? List.of("USAGE_LIMIT_LOW") : List.of();
            return MeetingLambdaResponses.success(MeetingAskLambdaData.from(result), UsageInfo.from(usage), warnings, executionId);
        } catch (RuntimeException e) {
            return MeetingLambdaResponses.mapException(e, executionId);
        } catch (Exception e) {
            return MeetingLambdaResponses.mapException(new MalformedRequestException(e), executionId);
        } finally {
            if (usage != null && !success) {
                usageChecker.release(new UserId(userIdValue), PRODUCT, usage.period());
            }
            if (userIdValue != null) {
                auditRepository.record(new AuditRecord(userIdValue, executionId, PRODUCT, "ask", success, clock.instant()));
            }
        }
    }
}
