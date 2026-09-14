package com.cead.prospect.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.application.usage.UsageCheckResult;
import com.cead.platform.application.usage.UsageChecker;
import com.cead.platform.domain.audit.AuditRecord;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.response.UsageInfo;
import com.cead.prospect.application.workflow.ImportContactsFromFileResult;
import com.cead.prospect.application.workflow.ImportContactsFromFileUseCase;
import com.cead.prospect.saas.CurrentMailchimpUser;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * F003: {@code POST /mailchimp/import}, protected by the API Gateway TokenAuthorizer. Same
 * pattern as {@link MailchimpExportLambdaHandler}; reuses {@link ImportContactsFromFileUseCase}
 * unchanged. Note: {@code filePath} only has a valid meaning in SaaS production once the
 * Lusha-&gt;Mailchimp S3 handoff exists (deferred to the Lusha phase, F003 §11) - in Lambda's own
 * ephemeral {@code /tmp}, this handler is complete and tested but not yet practically useful for
 * that cross-product flow.
 */
public class MailchimpImportLambdaHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "MAILCHIMP";

    private final ImportContactsFromFileUseCase useCase;
    private final EntitlementChecker entitlementChecker;
    private final UsageChecker usageChecker;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public MailchimpImportLambdaHandler() {
        this(
                MailchimpLambdaContext.bean(ImportContactsFromFileUseCase.class),
                MailchimpLambdaContext.bean(EntitlementChecker.class),
                MailchimpLambdaContext.bean(UsageChecker.class),
                MailchimpLambdaContext.bean(AuditRepository.class),
                MailchimpLambdaContext.bean("platformClock", Clock.class));
    }

    MailchimpImportLambdaHandler(
            ImportContactsFromFileUseCase useCase,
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
        String executionId = null;
        boolean success = false;
        UsageCheckResult usage = null;
        try {
            userIdValue = AuthorizerContext.userId(event);
            UserId userId = new UserId(userIdValue);

            entitlementChecker.requireAccess(userId, PRODUCT);
            // F004A: reserve, not increment - see MailchimpExportLambdaHandler's note.
            usage = usageChecker.reserve(userId, PRODUCT);

            MailchimpImportLambdaRequest request =
                    LambdaJson.MAPPER.readValue(event.getBody(), MailchimpImportLambdaRequest.class);

            CurrentMailchimpUser.set(userId.value());
            try {
                ImportContactsFromFileResult result = useCase.execute(request.toCommand());
                executionId = result.executionId().value();
                success = true;
                List<String> warnings = usage.warning() ? List.of("USAGE_LIMIT_LOW") : List.of();
                return MailchimpLambdaResponses.success(
                        MailchimpImportData.from(result), UsageInfo.from(usage), warnings, executionId);
            } finally {
                CurrentMailchimpUser.clear();
            }
        } catch (RuntimeException e) {
            if (executionId == null) {
                executionId = "exec_" + UUID.randomUUID();
            }
            return MailchimpLambdaResponses.mapException(e, executionId);
        } catch (Exception e) {
            if (executionId == null) {
                executionId = "exec_" + UUID.randomUUID();
            }
            return MailchimpLambdaResponses.mapException(new MalformedRequestException(e), executionId);
        } finally {
            if (usage != null && !success) {
                usageChecker.release(new UserId(userIdValue), PRODUCT, usage.period());
            }
            if (userIdValue != null && executionId != null) {
                auditRepository.record(
                        new AuditRecord(userIdValue, executionId, PRODUCT, "import", success, clock.instant()));
            }
        }
    }
}
