package com.cead.meeting.lambda;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.meeting.domain.exception.MeetingDocumentNotFoundException;
import com.cead.meeting.domain.exception.TextExtractionException;
import com.cead.meeting.domain.exception.UnsupportedDocumentTypeException;
import com.cead.platform.domain.entitlement.EntitlementDeniedException;
import com.cead.platform.domain.usage.UsageLimitExceededException;
import com.cead.platform.response.SaasError;
import com.cead.platform.response.SaasErrorResponse;
import com.cead.platform.response.SaasSuccessResponse;
import com.cead.platform.response.UsageInfo;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The standard SaaS envelope (F003 §8), same shape Mailchimp/Gmail already use - no providerUsage concept for Meeting. */
final class MeetingLambdaResponses {

    private static final Logger log = LoggerFactory.getLogger(MeetingLambdaResponses.class);

    private MeetingLambdaResponses() {}

    static APIGatewayProxyResponseEvent success(Object data, UsageInfo usage, List<String> warnings, String executionId) {
        return json(200, SaasSuccessResponse.of(data, usage, warnings, executionId));
    }

    static APIGatewayProxyResponseEvent successNoUsage(Object data, String executionId) {
        return json(200, SaasSuccessResponse.of(data, null, List.of(), executionId));
    }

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
        if (e instanceof MeetingDocumentNotFoundException) {
            return error(404, "DOCUMENT_NOT_FOUND", e.getMessage(), null, execId);
        }
        if (e instanceof UnsupportedDocumentTypeException) {
            return error(400, "UNSUPPORTED_DOCUMENT_TYPE", e.getMessage(), "Upload a .txt, .md, .docx, or .pdf file.", execId);
        }
        if (e instanceof TextExtractionException) {
            return error(422, "TEXT_EXTRACTION_FAILED", e.getMessage(), null, execId);
        }
        if (e instanceof MalformedRequestException) {
            return error(400, "VALIDATION_ERROR", "Request body could not be parsed.", null, execId);
        }
        if (e instanceof IllegalArgumentException) {
            return error(400, "VALIDATION_ERROR", e.getMessage(), null, execId);
        }
        // §12/§16: log the type + message for operability - never the document/prompt content,
        // which no exception in this codebase's Meeting call chain ever carries in its message.
        log.error("stage=unhandled_exception executionId={} type={} message={}", execId, e.getClass().getName(), e.getMessage());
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
        if (e instanceof MeetingDocumentNotFoundException) {
            return "DOCUMENT_NOT_FOUND";
        }
        if (e instanceof UnsupportedDocumentTypeException) {
            return "UNSUPPORTED_DOCUMENT_TYPE";
        }
        if (e instanceof TextExtractionException) {
            return "TEXT_EXTRACTION_FAILED";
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
                    .withHeaders(Map.of("Content-Type", "application/json", "Access-Control-Allow-Origin", "*"))
                    .withBody(MeetingLambdaJson.MAPPER.writeValueAsString(body));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize Lambda response", e);
        }
    }
}
