package com.cead.prospect.exception;

/**
 * The request cannot be executed as supplied.
 *
 * <p>Thrown before any external call is made. For Lusha this is the guard that keeps an invalid
 * request from ever reaching a credit-consuming endpoint.
 */
public class ValidationException extends ProspectAutomationException {

    public ValidationException(String message) {
        super(ErrorCode.VALIDATION_ERROR, message);
    }

    public ValidationException(String message, String technicalDetail) {
        super(ErrorCode.VALIDATION_ERROR, message, technicalDetail);
    }
}
