package com.cead.gcpterraform.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.gcpterraform.domain.GcpServiceCatalog;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.audit.LambdaAudit;
import com.cead.platform.domain.user.UserId;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * {@code get_supported_gcp_services}: returns the full V1 catalog (common requirements + every
 * supported service, each with its requirement checklist and expected Terraform resource types) so
 * the calling LLM knows exactly what it may offer without guessing. Entitlement-gated, but never
 * usage-metered - reading the catalog is not itself an infrastructure action, mirroring the
 * established non-metered "preview"/"account-check" pattern (see {@code LushaUsageLambdaHandler}).
 */
public class GetSupportedGcpServicesLambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final String PRODUCT = "GCP_TERRAFORM";

    private final GcpServiceCatalog catalog;
    private final EntitlementChecker entitlementChecker;
    private final AuditRepository auditRepository;
    private final Clock clock;

    public GetSupportedGcpServicesLambdaHandler() {
        this(
                GcpTerraformLambdaContext.bean(GcpServiceCatalog.class),
                GcpTerraformLambdaContext.bean(EntitlementChecker.class),
                GcpTerraformLambdaContext.bean(AuditRepository.class),
                GcpTerraformLambdaContext.bean("platformClock", Clock.class));
    }

    GetSupportedGcpServicesLambdaHandler(
            GcpServiceCatalog catalog, EntitlementChecker entitlementChecker, AuditRepository auditRepository, Clock clock) {
        this.catalog = catalog;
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
            userIdValue = GcpTerraformAuthorizerContext.userId(event);
            entitlementChecker.requireAccess(new UserId(userIdValue), PRODUCT);

            success = true;
            return GcpTerraformLambdaResponses.successNoUsage(GcpServicesCatalogLambdaData.from(catalog), executionId);
        } catch (RuntimeException e) {
            errorCode = GcpTerraformLambdaResponses.errorCodeFor(e);
            return GcpTerraformLambdaResponses.mapException(e, executionId);
        } finally {
            if (userIdValue != null) {
                auditRepository.record(
                        LambdaAudit.of(userIdValue, executionId, PRODUCT, "get_supported_gcp_services", success, errorCode, startedAt, clock));
            }
        }
    }
}
