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
import com.cead.platform.response.ProviderUsageInfo;
import com.cead.platform.response.UsageInfo;
import com.cead.prospect.application.lusha.ExportLushaProspectsUseCase;
import com.cead.prospect.application.lusha.LushaExportResult;
import com.cead.prospect.saas.CurrentLushaUser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * {@code POST /lusha/export}: the SaaS-mode half of the chained Lusha-&gt;Mailchimp flow (D5).
 * Reuses {@link ExportLushaProspectsUseCase} completely unchanged - it writes the .xlsx to this
 * Lambda's own {@code /tmp} exactly as it does locally - then uploads that file to the shared
 * ephemeral handoff bucket and deletes the local copy. The response never carries the dataset,
 * only {@code bucket}/{@code key} (see {@link LushaExportLambdaData}). Metered like {@code search}
 * (aloApp usage reservation) and billed by Lusha like the local export tool - searching bills per
 * result, {@code reveal} bills again per contact per field.
 */
public class LushaExportLambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "LUSHA";
    private static final String HANDOFF_KEY_PREFIX = "lusha-exports";

    private final ExportLushaProspectsUseCase useCase;
    private final EntitlementChecker entitlementChecker;
    private final UsageChecker usageChecker;
    private final AuditRepository auditRepository;
    private final EphemeralS3Handoff handoff;
    private final Clock clock;

    public LushaExportLambdaHandler() {
        this(
                LushaLambdaContext.bean(ExportLushaProspectsUseCase.class),
                LushaLambdaContext.bean(EntitlementChecker.class),
                LushaLambdaContext.bean(UsageChecker.class),
                LushaLambdaContext.bean(AuditRepository.class),
                LushaLambdaContext.bean(EphemeralS3Handoff.class),
                LushaLambdaContext.bean("platformClock", Clock.class));
    }

    LushaExportLambdaHandler(
            ExportLushaProspectsUseCase useCase,
            EntitlementChecker entitlementChecker,
            UsageChecker usageChecker,
            AuditRepository auditRepository,
            EphemeralS3Handoff handoff,
            Clock clock) {
        this.useCase = useCase;
        this.entitlementChecker = entitlementChecker;
        this.usageChecker = usageChecker;
        this.auditRepository = auditRepository;
        this.handoff = handoff;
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
            userIdValue = LushaAuthorizerContext.userId(event);
            UserId userId = new UserId(userIdValue);

            entitlementChecker.requireAccess(userId, PRODUCT);
            usage = usageChecker.reserve(userId, PRODUCT);

            LushaExportLambdaRequest request =
                    LushaLambdaJson.MAPPER.readValue(
                            event.getBody() == null || event.getBody().isBlank() ? "{}" : event.getBody(),
                            LushaExportLambdaRequest.class);

            CurrentLushaUser.set(userId.value());
            Path localFile = null;
            try {
                LushaExportResult result = useCase.execute(request.toCommand());
                executionId = result.executionId().value();
                localFile = result.file().filePath();

                String key = handoff.upload(HANDOFF_KEY_PREFIX, localFile);
                success = true;

                List<String> warnings = usage.warning() ? List.of("USAGE_LIMIT_LOW") : List.of();
                ProviderUsageInfo providerUsage =
                        new ProviderUsageInfo(
                                PRODUCT, null, null, null, null, (long) result.totalCreditsCharged(), null, null);
                return LushaLambdaResponses.success(
                        LushaExportLambdaData.from(result, handoff.bucketName(), key),
                        UsageInfo.from(usage),
                        providerUsage,
                        warnings,
                        executionId);
            } finally {
                if (localFile != null) {
                    // /tmp is ephemeral anyway, but a warm Lambda can be reused across invocations -
                    // don't leave prior users' exports lying around for the next one.
                    deleteQuietly(localFile);
                }
                CurrentLushaUser.clear();
            }
        } catch (RuntimeException e) {
            if (executionId == null) {
                executionId = "exec_" + UUID.randomUUID();
            }
            errorCode = LushaLambdaResponses.errorCodeFor(e);
            return LushaLambdaResponses.mapException(e, executionId);
        } catch (Exception e) {
            if (executionId == null) {
                executionId = "exec_" + UUID.randomUUID();
            }
            errorCode = LushaLambdaResponses.errorCodeFor(new MalformedRequestException(e));
            return LushaLambdaResponses.mapException(new MalformedRequestException(e), executionId);
        } finally {
            if (usage != null && !success) {
                usageChecker.release(new UserId(userIdValue), PRODUCT, usage.period());
            }
            if (userIdValue != null && executionId != null) {
                auditRepository.record(
                        LambdaAudit.of(userIdValue, executionId, PRODUCT, "export_prospects", success, errorCode, startedAt, clock));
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
