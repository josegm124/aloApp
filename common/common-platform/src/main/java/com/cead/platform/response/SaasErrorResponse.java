package com.cead.platform.response;

/** The standard SaaS error envelope. Never carries a stack trace - only {@code error}. */
public record SaasErrorResponse(boolean success, SaasError error, String executionId) {

    public static SaasErrorResponse of(SaasError error, String executionId) {
        return new SaasErrorResponse(false, error, executionId);
    }
}
