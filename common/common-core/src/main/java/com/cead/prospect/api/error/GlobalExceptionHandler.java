package com.cead.prospect.api.error;

import com.cead.prospect.api.dto.common.ApiErrorResponse;
import com.cead.prospect.api.dto.common.RetryGuidance;
import com.cead.prospect.exception.ErrorCode;
import com.cead.prospect.exception.ExternalApiException;
import com.cead.prospect.exception.ProspectAutomationException;
import com.cead.prospect.exception.RateLimitException;
import com.cead.prospect.infrastructure.logging.ExecutionScope;
import com.cead.prospect.infrastructure.logging.LogSanitizer;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Turns every exception into the one documented error shape.
 *
 * <p>Two rules are enforced here and nowhere else:
 *
 * <ol>
 *   <li>The caller never receives a stack trace or an unfiltered provider message.
 *   <li>The full technical context is written to the log, correlated by {@code executionId}.
 * </ol>
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ProspectAutomationException.class)
    public ResponseEntity<ApiErrorResponse> handleDomain(ProspectAutomationException ex) {
        ErrorCode code = ex.errorCode();
        // The exception captured the id while the execution scope was still open; by now it is
        // gone from the MDC, so preferring the captured value is what keeps the id in the response
        // identical to the one in execution.log.
        String executionId =
                ex.executionId() != null ? ex.executionId() : currentExecutionId();

        String provider = null;
        Integer providerStatus = null;
        if (ex instanceof ExternalApiException external) {
            provider = external.provider();
            providerStatus = external.httpStatus();
        }

        // Full context goes to the log; only the safe subset goes over the wire.
        log.warn(
                "handled code={} executionId={} provider={} providerHttpStatus={} message={} detail={}",
                code,
                executionId,
                provider,
                providerStatus,
                LogSanitizer.sanitize(ex.getMessage()),
                LogSanitizer.sanitize(ex.technicalDetail()));

        ApiErrorResponse body =
                new ApiErrorResponse(
                        executionId,
                        code.name(),
                        ex.getMessage(),
                        guidanceFor(ex),
                        provider,
                        providerStatus,
                        null,
                        Instant.now());
        return ResponseEntity.status(code.httpStatus()).body(body);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleBeanValidation(MethodArgumentNotValidException ex) {
        List<ApiErrorResponse.FieldError> fieldErrors =
                ex.getBindingResult().getFieldErrors().stream()
                        .map(
                                fe ->
                                        new ApiErrorResponse.FieldError(
                                                fe.getField(),
                                                fe.getDefaultMessage() == null
                                                        ? "is invalid"
                                                        : fe.getDefaultMessage()))
                        .toList();

        // Global (class-level) constraints have no field, so surface them too.
        List<ApiErrorResponse.FieldError> globalErrors =
                ex.getBindingResult().getGlobalErrors().stream()
                        .map(
                                ge ->
                                        new ApiErrorResponse.FieldError(
                                                ge.getObjectName(),
                                                ge.getDefaultMessage() == null
                                                        ? "is invalid"
                                                        : ge.getDefaultMessage()))
                        .toList();

        List<ApiErrorResponse.FieldError> all =
                java.util.stream.Stream.concat(fieldErrors.stream(), globalErrors.stream()).toList();

        String executionId = currentExecutionId();
        log.warn("handled code=VALIDATION_ERROR executionId={} fieldErrors={}", executionId, all.size());

        return ResponseEntity.status(ErrorCode.VALIDATION_ERROR.httpStatus())
                .body(
                        new ApiErrorResponse(
                                executionId,
                                ErrorCode.VALIDATION_ERROR.name(),
                                "The request failed validation. No external provider was contacted"
                                        + " and no credits were consumed.",
                                RetryGuidance.FIX_REQUEST_AND_RETRY,
                                null,
                                null,
                                all,
                                Instant.now()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadableBody(HttpMessageNotReadableException ex) {
        String executionId = currentExecutionId();
        log.warn(
                "handled code=VALIDATION_ERROR executionId={} reason=unreadable-body detail={}",
                executionId,
                LogSanitizer.sanitize(ex.getMostSpecificCause().getMessage()));
        return ResponseEntity.status(ErrorCode.VALIDATION_ERROR.httpStatus())
                .body(
                        ApiErrorResponse.of(
                                executionId,
                                ErrorCode.VALIDATION_ERROR.name(),
                                "The request body is not valid JSON or does not match the expected"
                                        + " schema.",
                                RetryGuidance.FIX_REQUEST_AND_RETRY));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        String executionId = currentExecutionId();
        return ResponseEntity.status(ErrorCode.VALIDATION_ERROR.httpStatus())
                .body(
                        new ApiErrorResponse(
                                executionId,
                                ErrorCode.VALIDATION_ERROR.name(),
                                "A path or query parameter has the wrong type.",
                                RetryGuidance.FIX_REQUEST_AND_RETRY,
                                null,
                                null,
                                List.of(
                                        new ApiErrorResponse.FieldError(
                                                ex.getName(), "could not be converted")),
                                Instant.now()));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNoRoute(NoResourceFoundException ex) {
        String executionId = currentExecutionId();
        return ResponseEntity.status(404)
                .body(
                        ApiErrorResponse.of(
                                executionId,
                                "ENDPOINT_NOT_FOUND",
                                "No operation is mapped to this path. Consult /v3/api-docs for the"
                                        + " available operations.",
                                RetryGuidance.FIX_REQUEST_AND_RETRY));
    }

    /** Anything unforeseen. The exception is logged in full; the caller gets nothing technical. */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(Exception ex) {
        String executionId = currentExecutionId();
        log.error("handled code=INTERNAL_ERROR executionId={}", executionId, ex);
        return ResponseEntity.status(ErrorCode.INTERNAL_ERROR.httpStatus())
                .body(
                        ApiErrorResponse.of(
                                executionId,
                                ErrorCode.INTERNAL_ERROR.name(),
                                "The operation failed for an unexpected reason. See execution.log"
                                        + " for this executionId.",
                                RetryGuidance.DO_NOT_RETRY));
    }

    private RetryGuidance guidanceFor(ProspectAutomationException ex) {
        if (ex instanceof RateLimitException) {
            return RetryGuidance.RETRY_AFTER_DELAY;
        }
        return switch (ex.errorCode()) {
            case VALIDATION_ERROR -> RetryGuidance.FIX_REQUEST_AND_RETRY;
            case RATE_LIMIT_ERROR -> RetryGuidance.RETRY_AFTER_DELAY;
            case EXTERNAL_API_ERROR, FILE_EXPORT_ERROR -> RetryGuidance.RETRY_SAFE;
            // Credentials, credits and missing resources all need a human or a different request.
            case AUTHENTICATION_ERROR,
                    SECRET_NOT_FOUND,
                    CAMPAIGN_NOT_FOUND,
                    AUDIENCE_NOT_FOUND,
                    AUTOMATION_NOT_FOUND,
                    LUSHA_CREDIT_RISK,
                    CONFIGURATION_ERROR,
                    INTERNAL_ERROR -> RetryGuidance.DO_NOT_RETRY;
        };
    }

    /**
     * Reuses the executionId of the in-flight execution when there is one, so an error line can be
     * joined to the stages that preceded it. Falls back to a fresh id for failures that happen
     * before an execution starts (bad JSON, unmapped route).
     */
    private String currentExecutionId() {
        String fromMdc = MDC.get(ExecutionScope.MDC_EXECUTION_ID);
        return fromMdc != null ? fromMdc : UUID.randomUUID().toString();
    }
}
