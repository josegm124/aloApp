package com.cead.prospect.exception;

import com.cead.prospect.infrastructure.logging.ExecutionScope;
import org.slf4j.MDC;

/**
 * Base type for every failure this application reports to a caller.
 *
 * <p>Carries an {@link ErrorCode} plus an optional technical detail. The detail is written to the
 * log for diagnosis and is never returned over HTTP: only the code and a safe, human-readable
 * message cross the wire.
 *
 * <p>The failing execution's id is captured <em>at construction</em>, from the MDC. This matters:
 * by the time the exception reaches {@code GlobalExceptionHandler} the execution scope has already
 * been unwound, so reading the MDC there would produce a different id and the error the user sees
 * would not match anything in {@code execution.log}. Capturing it here makes correlation automatic
 * at every throw site, without each one having to remember.
 */
public class ProspectAutomationException extends RuntimeException {

    private final ErrorCode errorCode;
    private final String technicalDetail;
    private final String executionId;

    public ProspectAutomationException(ErrorCode errorCode, String message) {
        this(errorCode, message, null, null);
    }

    public ProspectAutomationException(ErrorCode errorCode, String message, String technicalDetail) {
        this(errorCode, message, technicalDetail, null);
    }

    public ProspectAutomationException(
            ErrorCode errorCode, String message, String technicalDetail, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
        this.technicalDetail = technicalDetail;
        this.executionId = MDC.get(ExecutionScope.MDC_EXECUTION_ID);
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    /** Extra context for the log only. Never returned to the caller. */
    public String technicalDetail() {
        return technicalDetail;
    }

    /** Id of the execution that was in flight, or null if the failure preceded one. */
    public String executionId() {
        return executionId;
    }
}
