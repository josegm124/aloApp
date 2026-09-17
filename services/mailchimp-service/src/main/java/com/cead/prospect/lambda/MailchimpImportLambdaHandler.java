package com.cead.prospect.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.application.usage.UsageCheckResult;
import com.cead.platform.application.usage.UsageChecker;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.audit.LambdaAudit;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.infrastructure.handoff.EphemeralS3Handoff;
import com.cead.platform.response.UsageInfo;
import com.cead.prospect.application.workflow.ImportContactsFromFileResult;
import com.cead.prospect.application.workflow.ImportContactsFromFileUseCase;
import com.cead.prospect.domain.export.ExportSubdirectory;
import com.cead.prospect.exception.ValidationException;
import com.cead.prospect.infrastructure.export.ExportPathResolver;
import com.cead.prospect.saas.CurrentMailchimpUser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * F003/D5: {@code POST /mailchimp/import}, protected by the API Gateway TokenAuthorizer. Reuses
 * {@link ImportContactsFromFileUseCase} unchanged. Accepts either {@code filePath} (only
 * meaningful in local mode, where both sides share one filesystem) or {@code s3Bucket}/{@code
 * s3Key} (the SaaS-mode handoff, since this Lambda's own {@code /tmp} never sees a file the Lusha
 * export Lambda wrote) - in the S3 case this handler downloads the object under this Lambda's
 * {@code /tmp/prospect-automation/lusha/} (the one directory {@link ImportContactsFromFileUseCase}
 * already accepts a path from), then deletes both the local copy and the S3 object once the import
 * finishes, success or failure - upload-process-discard, never a store (see {@link
 * EphemeralS3Handoff}).
 */
public class MailchimpImportLambdaHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "MAILCHIMP";

    private final ImportContactsFromFileUseCase useCase;
    private final EntitlementChecker entitlementChecker;
    private final UsageChecker usageChecker;
    private final AuditRepository auditRepository;
    private final EphemeralS3Handoff handoff;
    private final ExportPathResolver pathResolver;
    private final Clock clock;

    public MailchimpImportLambdaHandler() {
        this(
                MailchimpLambdaContext.bean(ImportContactsFromFileUseCase.class),
                MailchimpLambdaContext.bean(EntitlementChecker.class),
                MailchimpLambdaContext.bean(UsageChecker.class),
                MailchimpLambdaContext.bean(AuditRepository.class),
                MailchimpLambdaContext.bean(EphemeralS3Handoff.class),
                MailchimpLambdaContext.bean(ExportPathResolver.class),
                MailchimpLambdaContext.bean("platformClock", Clock.class));
    }

    MailchimpImportLambdaHandler(
            ImportContactsFromFileUseCase useCase,
            EntitlementChecker entitlementChecker,
            UsageChecker usageChecker,
            AuditRepository auditRepository,
            EphemeralS3Handoff handoff,
            ExportPathResolver pathResolver,
            Clock clock) {
        this.useCase = useCase;
        this.entitlementChecker = entitlementChecker;
        this.usageChecker = usageChecker;
        this.auditRepository = auditRepository;
        this.handoff = handoff;
        this.pathResolver = pathResolver;
        this.clock = clock;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        Instant startedAt = clock.instant();
        String userIdValue = null;
        String executionId = null;
        boolean success = false;
        String errorCode = null;
        UsageCheckResult usage = null;
        try {
            userIdValue = AuthorizerContext.userId(event);
            UserId userId = new UserId(userIdValue);

            entitlementChecker.requireAccess(userId, PRODUCT);
            // F004A: reserve, not increment - see MailchimpExportLambdaHandler's note.
            usage = usageChecker.reserve(userId, PRODUCT);

            MailchimpImportLambdaRequest request =
                    LambdaJson.MAPPER.readValue(event.getBody(), MailchimpImportLambdaRequest.class);
            boolean fromS3 = request.s3Key() != null && !request.s3Key().isBlank();
            if ((request.filePath() == null || request.filePath().isBlank()) && !fromS3) {
                throw new ValidationException("Either filePath or s3Bucket/s3Key is required.");
            }

            CurrentMailchimpUser.set(userId.value());
            Path downloadedFile = null;
            try {
                String resolvedFilePath = request.filePath();
                if (fromS3) {
                    String fileName = request.s3Key().substring(request.s3Key().lastIndexOf('/') + 1);
                    downloadedFile = pathResolver.directoryFor(ExportSubdirectory.LUSHA).resolve(fileName);
                    handoff.downloadTo(request.s3Key(), downloadedFile);
                    resolvedFilePath = downloadedFile.toString();
                }

                ImportContactsFromFileResult result = useCase.execute(request.toCommand(resolvedFilePath));
                executionId = result.executionId().value();
                success = true;
                List<String> warnings = usage.warning() ? List.of("USAGE_LIMIT_LOW") : List.of();
                return MailchimpLambdaResponses.success(
                        MailchimpImportData.from(result), UsageInfo.from(usage), warnings, executionId);
            } finally {
                if (downloadedFile != null) {
                    deleteQuietly(downloadedFile);
                    handoff.delete(request.s3Key());
                }
                CurrentMailchimpUser.clear();
            }
        } catch (RuntimeException e) {
            if (executionId == null) {
                executionId = "exec_" + UUID.randomUUID();
            }
            errorCode = MailchimpLambdaResponses.errorCodeFor(e);
            return MailchimpLambdaResponses.mapException(e, executionId);
        } catch (Exception e) {
            if (executionId == null) {
                executionId = "exec_" + UUID.randomUUID();
            }
            errorCode = MailchimpLambdaResponses.errorCodeFor(new MalformedRequestException(e));
            return MailchimpLambdaResponses.mapException(new MalformedRequestException(e), executionId);
        } finally {
            if (usage != null && !success) {
                usageChecker.release(new UserId(userIdValue), PRODUCT, usage.period());
            }
            if (userIdValue != null && executionId != null) {
                auditRepository.record(
                        LambdaAudit.of(userIdValue, executionId, PRODUCT, "import", success, errorCode, startedAt, clock));
            }
        }
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // Best-effort cleanup only - /tmp is wiped on the next cold start regardless.
        }
    }
}
