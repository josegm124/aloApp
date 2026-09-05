package com.cead.prospect.exception;

import org.springframework.http.HttpStatus;

/**
 * Stable, machine-readable error taxonomy.
 *
 * <p>These codes are part of the public contract: an LLM client is expected to branch on
 * {@code code}, not on the human-readable message. Each code carries the HTTP status it maps to so
 * the mapping lives in exactly one place.
 *
 * <p>The status choices are deliberate and tell a caller whether retrying can ever help:
 * <ul>
 *   <li>{@code 400} — the caller can fix the request and retry.
 *   <li>{@code 402}/{@code 503} — a human operator must act (credits, credentials). Do not retry.
 *   <li>{@code 429} — retry later, after the indicated wait.
 *   <li>{@code 502}/{@code 500} — upstream or local failure; retry only if the operation is safe.
 * </ul>
 */
public enum ErrorCode {

    /** The request is malformed, incomplete, or self-contradictory. Fix the request and retry. */
    VALIDATION_ERROR(HttpStatus.BAD_REQUEST),

    /** The external provider rejected our credentials. A human must fix the stored secret. */
    AUTHENTICATION_ERROR(HttpStatus.BAD_GATEWAY),

    /** The external provider returned an unexpected error. */
    EXTERNAL_API_ERROR(HttpStatus.BAD_GATEWAY),

    /** The external provider throttled us. Retry after the delay reported by the provider. */
    RATE_LIMIT_ERROR(HttpStatus.TOO_MANY_REQUESTS),

    /** The result set could not be written to disk. */
    FILE_EXPORT_ERROR(HttpStatus.INTERNAL_SERVER_ERROR),

    /** A required credential is not present in the macOS Keychain. Register it, then retry. */
    SECRET_NOT_FOUND(HttpStatus.SERVICE_UNAVAILABLE),

    /** The requested Mailchimp campaign does not exist or is not visible to this account. */
    CAMPAIGN_NOT_FOUND(HttpStatus.NOT_FOUND),

    /** The requested Mailchimp audience/list does not exist or is not visible to this account. */
    AUDIENCE_NOT_FOUND(HttpStatus.NOT_FOUND),

    /**
     * The requested Mailchimp automation workflow, or an email within it, does not exist or is not
     * visible to this account.
     */
    AUTOMATION_NOT_FOUND(HttpStatus.NOT_FOUND),

    /**
     * The operation was refused because it would have consumed Lusha credits under unsafe
     * conditions, or Lusha reported insufficient credits. Never retried automatically.
     */
    LUSHA_CREDIT_RISK(HttpStatus.PAYMENT_REQUIRED),

    /**
     * A local operation was requested that this application's own configuration cannot support yet
     * — for example, creating a new Mailchimp audience while {@code app.mailchimp.audience-defaults}
     * is still unset. A human must edit {@code application.yml}; retrying the same request will not
     * help.
     */
    CONFIGURATION_ERROR(HttpStatus.INTERNAL_SERVER_ERROR),

    /** Unexpected local failure. */
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR);

    private final HttpStatus httpStatus;

    ErrorCode(HttpStatus httpStatus) {
        this.httpStatus = httpStatus;
    }

    public HttpStatus httpStatus() {
        return httpStatus;
    }
}
