package com.cead.prospect.lambda;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.domain.entitlement.EntitlementDeniedException;
import com.cead.platform.domain.usage.UsageLimitExceededException;
import com.cead.platform.response.SaasError;
import com.cead.platform.response.SaasErrorResponse;
import com.cead.platform.response.SaasSuccessResponse;
import com.cead.platform.response.UsageInfo;
import com.cead.prospect.exception.ProspectAutomationException;
import com.cead.prospect.exception.SecretNotFoundException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The standard SaaS envelope (F003 §8) plus provider-error translation - the reference response
 * shape every later product Lambda (Lusha, Gmail) follows. Never exposes a raw stack trace.
 */
final class MailchimpLambdaResponses {

    private MailchimpLambdaResponses() {}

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
                    "Subscribe to " + ex.product() + " from aloApp before retrying.",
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
        if (e instanceof SecretNotFoundException) {
            return error(
                    409,
                    "INTEGRATION_NOT_CONFIGURED",
                    "Mailchimp is not configured for this user.",
                    "Connect Mailchimp from aloApp before retrying.",
                    execId);
        }
        if (e instanceof MalformedRequestException) {
            return error(400, "VALIDATION_ERROR", "Request body could not be parsed.", null, execId);
        }
        if (e instanceof ProspectAutomationException ex) {
            return error(ex.errorCode().httpStatus().value(), ex.errorCode().name(), ex.getMessage(), null, execId);
        }
        return error(500, "INTERNAL_ERROR", "An unexpected error occurred.", null, execId);
    }

    /**
     * The same machine-readable code {@link #mapException} puts in the response body, for the
     * audit trail (release hardening) - kept intentionally independent of {@link #mapException}'s
     * own if-chain (rather than refactoring that well-tested method to return it) to avoid any
     * risk of changing its existing response-building behavior.
     */
    static String errorCodeFor(RuntimeException e) {
        if (e instanceof EntitlementDeniedException) {
            return "ENTITLEMENT_DENIED";
        }
        if (e instanceof UsageLimitExceededException) {
            return "USAGE_LIMIT_EXCEEDED";
        }
        if (e instanceof SecretNotFoundException) {
            return "INTEGRATION_NOT_CONFIGURED";
        }
        if (e instanceof MalformedRequestException) {
            return "VALIDATION_ERROR";
        }
        if (e instanceof ProspectAutomationException ex) {
            return ex.errorCode().name();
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
                    .withBody(LambdaJson.MAPPER.writeValueAsString(body));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize Lambda response", e);
        }
    }
}
