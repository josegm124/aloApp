package com.cead.gcpterraform.lambda;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.domain.entitlement.EntitlementDeniedException;
import com.cead.platform.domain.usage.UsageLimitExceededException;
import com.cead.platform.response.SaasError;
import com.cead.platform.response.SaasErrorResponse;
import com.cead.platform.response.SaasSuccessResponse;
import com.cead.platform.response.UsageInfo;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The standard SaaS envelope (reused unchanged from Lusha/Gmail). This product's two use cases
 * never throw domain exceptions of their own - {@code INCOMPLETE}/{@code UNSUPPORTED_SERVICE}/
 * {@code INVALID} are all ordinary result values, not failures - so this mapper only needs the
 * shared platform exceptions plus the generic parse/fallback cases.
 */
final class GcpTerraformLambdaResponses {

    private GcpTerraformLambdaResponses() {}

    /** For the two non-metered routes (get_supported_gcp_services, validate_gcp_infrastructure_request). */
    static APIGatewayProxyResponseEvent successNoUsage(Object data, String executionId) {
        return json(200, SaasSuccessResponse.of(data, null, List.of(), executionId));
    }

    /** For the one aloApp-usage-metered route (validate_generated_terraform). */
    static APIGatewayProxyResponseEvent success(Object data, UsageInfo usage, List<String> warnings, String executionId) {
        return json(200, SaasSuccessResponse.of(data, usage, warnings, executionId));
    }

    /**
     * @param executionId the execution's own id if one was already generated before the failure,
     *     or null if the failure happened before any execution began (entitlement/usage checks) -
     *     in which case a fresh id is minted so every response still carries one.
     */
    static APIGatewayProxyResponseEvent mapException(RuntimeException e, String executionId) {
        String execId = executionId == null ? "exec_" + UUID.randomUUID() : executionId;

        if (e instanceof EntitlementDeniedException ex) {
            return error(
                    403,
                    "ENTITLEMENT_DENIED",
                    "No active " + ex.product() + " entitlement for this account.",
                    "Subscribe to GCP Terraform Infrastructure Gate from aloApp before retrying.",
                    execId);
        }
        if (e instanceof UsageLimitExceededException ex) {
            return error(
                    429,
                    "USAGE_LIMIT_EXCEEDED",
                    "Monthly " + ex.product() + " usage limit reached for this billing period.",
                    "Wait for the next billing period, or contact support to raise your limit.",
                    execId);
        }
        if (e instanceof MalformedRequestException) {
            return error(400, "VALIDATION_ERROR", "Request body could not be parsed.", null, execId);
        }
        if (e instanceof IllegalArgumentException) {
            return error(400, "VALIDATION_ERROR", e.getMessage(), null, execId);
        }
        return error(500, "INTERNAL_ERROR", "An unexpected error occurred.", null, execId);
    }

    /**
     * The same machine-readable code {@link #mapException} puts in the response body, for the
     * audit trail - kept intentionally independent of {@link #mapException}'s own if-chain, matching
     * Lusha's/Gmail's established convention for this pair of methods.
     */
    static String errorCodeFor(RuntimeException e) {
        if (e instanceof EntitlementDeniedException) {
            return "ENTITLEMENT_DENIED";
        }
        if (e instanceof UsageLimitExceededException) {
            return "USAGE_LIMIT_EXCEEDED";
        }
        if (e instanceof MalformedRequestException) {
            return "VALIDATION_ERROR";
        }
        if (e instanceof IllegalArgumentException) {
            return "VALIDATION_ERROR";
        }
        return "INTERNAL_ERROR";
    }

    private static APIGatewayProxyResponseEvent error(
            int status, String code, String message, String suggestion, String executionId) {
        return json(status, SaasErrorResponse.of(SaasError.of(code, message, suggestion), executionId));
    }

    private static APIGatewayProxyResponseEvent json(int status, Object body) {
        try {
            return new APIGatewayProxyResponseEvent()
                    .withStatusCode(status)
                    .withHeaders(Map.of("Content-Type", "application/json"))
                    .withBody(GcpTerraformLambdaJson.MAPPER.writeValueAsString(body));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize Lambda response", e);
        }
    }
}
