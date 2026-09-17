package com.cead.prospect.lambda;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.platform.domain.entitlement.EntitlementDeniedException;
import com.cead.platform.domain.usage.UsageLimitExceededException;
import com.cead.platform.response.ProviderUsageInfo;
import com.cead.platform.response.SaasError;
import com.cead.platform.response.SaasErrorResponse;
import com.cead.platform.response.SaasSuccessResponse;
import com.cead.platform.response.UsageInfo;
import com.cead.prospect.application.lusha.saas.CreditConfirmationRequiredException;
import com.cead.prospect.application.lusha.saas.CreditCostChangedException;
import com.cead.prospect.application.lusha.saas.ProviderCreditsExhaustedException;
import com.cead.prospect.exception.CreditRiskException;
import com.cead.prospect.exception.ExternalApiException;
import com.cead.prospect.exception.ProspectAutomationException;
import com.cead.prospect.exception.SecretNotFoundException;
import com.cead.prospect.exception.ValidationException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The standard SaaS envelope (F003 §8) extended additively with {@code providerUsage} (F005),
 * plus Lusha-specific provider-error translation. Never exposes a raw stack trace.
 */
final class LushaLambdaResponses {

    private LushaLambdaResponses() {}

    /** For the two aloApp-usage-metered routes (search, reveal). */
    static APIGatewayProxyResponseEvent success(
            Object data, UsageInfo usage, ProviderUsageInfo providerUsage, List<String> warnings, String executionId) {
        return json(200, SaasSuccessResponse.of(data, usage, providerUsage, warnings, executionId));
    }

    /** For the two non-metered routes (getCreditUsage, quoteContactReveal) - no aloApp UsageInfo to report. */
    static APIGatewayProxyResponseEvent successNoUsage(Object data, ProviderUsageInfo providerUsage, String executionId) {
        return json(200, SaasSuccessResponse.of(data, null, providerUsage, List.of(), executionId));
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
                    "LUSHA_INTEGRATION_NOT_CONFIGURED",
                    "Lusha is not configured for this user.",
                    "Connect Lusha from aloApp before retrying.",
                    execId);
        }
        if (e instanceof MalformedRequestException) {
            return error(400, "VALIDATION_ERROR", "Request body could not be parsed.", null, execId);
        }
        if (e instanceof CreditConfirmationRequiredException ex) {
            return error(
                    409,
                    "CREDIT_CONFIRMATION_REQUIRED",
                    ex.getMessage(),
                    "Set confirmSpend=true after confirming the estimated cost with the user.",
                    execId);
        }
        if (e instanceof CreditCostChangedException ex) {
            SaasError err =
                    SaasError.ofCreditCostChanged(
                            "CREDIT_COST_CHANGED",
                            ex.getMessage(),
                            ex.quotedCredits(),
                            ex.currentRequiredCredits(),
                            "Inform the user of the new cost and request confirmation again.");
            return json(409, SaasErrorResponse.of(err, execId));
        }
        if (e instanceof ProviderCreditsExhaustedException || e instanceof CreditRiskException) {
            return error(
                    402,
                    "PROVIDER_CREDITS_EXHAUSTED",
                    e.getMessage(),
                    "Top up Lusha credits, or reduce the number of contacts/fields requested.",
                    execId);
        }
        if (e instanceof ValidationException) {
            return error(400, "VALIDATION_ERROR", e.getMessage(), null, execId);
        }
        if (e instanceof ExternalApiException ex) {
            // A null httpStatus means the failure never reached Lusha (transport/connectivity); a
            // real upstream status means Lusha responded but with an error.
            boolean transportFailure = ex.httpStatus() == null;
            return error(
                    transportFailure ? 503 : 502,
                    transportFailure ? "LUSHA_PROVIDER_UNAVAILABLE" : "LUSHA_PROVIDER_ERROR",
                    "Lusha could not complete this request.",
                    null,
                    execId);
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
            return "LUSHA_INTEGRATION_NOT_CONFIGURED";
        }
        if (e instanceof MalformedRequestException) {
            return "VALIDATION_ERROR";
        }
        if (e instanceof CreditConfirmationRequiredException) {
            return "CREDIT_CONFIRMATION_REQUIRED";
        }
        if (e instanceof CreditCostChangedException) {
            return "CREDIT_COST_CHANGED";
        }
        if (e instanceof ProviderCreditsExhaustedException || e instanceof CreditRiskException) {
            return "PROVIDER_CREDITS_EXHAUSTED";
        }
        if (e instanceof ValidationException) {
            return "VALIDATION_ERROR";
        }
        if (e instanceof ExternalApiException ex) {
            return ex.httpStatus() == null ? "LUSHA_PROVIDER_UNAVAILABLE" : "LUSHA_PROVIDER_ERROR";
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
                    .withBody(LushaLambdaJson.MAPPER.writeValueAsString(body));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize Lambda response", e);
        }
    }
}
