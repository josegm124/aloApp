package com.cead.prospect.exception;

/**
 * An external provider (Mailchimp or Lusha) returned an error we cannot recover from.
 *
 * <p>The upstream HTTP status is retained so it can be logged and surfaced as {@code httpStatus} in
 * the error payload, which lets a caller distinguish "provider is down" from "we sent something the
 * provider disliked".
 */
public class ExternalApiException extends ProspectAutomationException {

    private final String provider;
    private final Integer httpStatus;

    public ExternalApiException(
            ErrorCode errorCode,
            String provider,
            Integer httpStatus,
            String message,
            String technicalDetail) {
        super(errorCode, message, technicalDetail);
        this.provider = provider;
        this.httpStatus = httpStatus;
    }

    public String provider() {
        return provider;
    }

    public Integer httpStatus() {
        return httpStatus;
    }
}
