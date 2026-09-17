package com.cead.gmail.lambda;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.gmail.domain.GmailAccountNotConnectedException;
import com.cead.gmail.domain.GmailAccountNotFoundException;
import com.cead.gmail.domain.GmailPermissionDeniedException;
import com.cead.gmail.domain.GmailProviderUnavailableException;
import com.cead.gmail.domain.GmailReauthorizationRequiredException;
import com.cead.gmail.domain.InvalidOAuthStateException;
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
 * The standard SaaS envelope (F003 pattern, reused unchanged) plus Gmail-specific error
 * translation. Never exposes a raw stack trace or a raw Google error.
 */
final class GmailLambdaResponses {

    private GmailLambdaResponses() {}

    static APIGatewayProxyResponseEvent success(Object data, UsageInfo usage, List<String> warnings, String executionId) {
        return json(200, SaasSuccessResponse.of(data, usage, warnings, executionId));
    }

    /**
     * @param executionId the execution's own id if one was already generated before the failure,
     *     or null if the failure happened before any execution began - in which case a fresh id is
     *     minted so every response still carries one.
     */
    static APIGatewayProxyResponseEvent mapException(RuntimeException e, String executionId) {
        String execId = executionId == null ? "exec_" + UUID.randomUUID() : executionId;

        if (e instanceof EntitlementDeniedException ex) {
            return error(
                    403,
                    "ENTITLEMENT_DENIED",
                    "No active " + ex.product() + " entitlement for this account.",
                    "Subscribe to Gmail from aloApp before retrying.",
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
        if (e instanceof GmailAccountNotConnectedException) {
            return error(409, "GMAIL_ACCOUNT_NOT_CONNECTED", e.getMessage(), "Connect a Gmail account from aloApp before retrying.", execId);
        }
        if (e instanceof GmailAccountNotFoundException) {
            return error(404, "GMAIL_ACCOUNT_NOT_FOUND", e.getMessage(), null, execId);
        }
        if (e instanceof GmailReauthorizationRequiredException) {
            return error(
                    409,
                    "GMAIL_REAUTHORIZATION_REQUIRED",
                    e.getMessage(),
                    "Reconnect this Gmail account from aloApp.",
                    execId);
        }
        if (e instanceof GmailPermissionDeniedException) {
            return error(403, "GMAIL_PERMISSION_DENIED", e.getMessage(), null, execId);
        }
        if (e instanceof GmailProviderUnavailableException) {
            return error(503, "GMAIL_PROVIDER_UNAVAILABLE", "Gmail is temporarily unavailable.", "Try again shortly.", execId);
        }
        if (e instanceof InvalidOAuthStateException) {
            return error(400, "GMAIL_OAUTH_STATE_INVALID", e.getMessage(), "Start the Gmail connect flow again from aloApp.", execId);
        }
        if (e instanceof MalformedRequestException) {
            return error(400, "VALIDATION_ERROR", e.getMessage(), null, execId);
        }
        if (e instanceof IllegalArgumentException) {
            return error(400, "VALIDATION_ERROR", e.getMessage(), null, execId);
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
        if (e instanceof GmailAccountNotConnectedException) {
            return "GMAIL_ACCOUNT_NOT_CONNECTED";
        }
        if (e instanceof GmailAccountNotFoundException) {
            return "GMAIL_ACCOUNT_NOT_FOUND";
        }
        if (e instanceof GmailReauthorizationRequiredException) {
            return "GMAIL_REAUTHORIZATION_REQUIRED";
        }
        if (e instanceof GmailPermissionDeniedException) {
            return "GMAIL_PERMISSION_DENIED";
        }
        if (e instanceof GmailProviderUnavailableException) {
            return "GMAIL_PROVIDER_UNAVAILABLE";
        }
        if (e instanceof InvalidOAuthStateException) {
            return "GMAIL_OAUTH_STATE_INVALID";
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
                    .withBody(GmailLambdaJson.MAPPER.writeValueAsString(body));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize Lambda response", e);
        }
    }
}
