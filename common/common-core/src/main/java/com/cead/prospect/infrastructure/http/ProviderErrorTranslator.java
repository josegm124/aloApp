package com.cead.prospect.infrastructure.http;

import com.cead.prospect.exception.ErrorCode;
import com.cead.prospect.exception.ExternalApiException;
import com.cead.prospect.exception.RateLimitException;
import com.cead.prospect.exception.ResourceNotFoundException;
import com.cead.prospect.infrastructure.logging.LogSanitizer;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Component;

/**
 * Maps an HTTP failure from any provider onto this application's error taxonomy, and decides
 * whether the failure may be retried.
 *
 * <p>Shared by both adapters because the status-code semantics are the same, and because the
 * decision "is this safe to repeat?" is too important to be re-implemented (and re-argued) per
 * provider.
 *
 * <p>The response body is read for diagnostics and always passed through
 * {@link LogSanitizer}: an upstream error body can echo back the request, and the request carried
 * an {@code Authorization} header.
 */
@Component
public class ProviderErrorTranslator {

    private static final int MAX_BODY_CHARS = 2_000;

    /**
     * Always throws.
     *
     * <p>Raises {@link RetryableCallException} for failures that may resolve on their own (429,
     * 5xx). Whether a retry actually happens is then decided by the {@link RetrySpec} at the call
     * site — which is how a credit-consuming call opts out.
     *
     * @param notFoundCode the error code to use for a 404, so the caller controls whether that
     *     means "campaign" or "audience"
     */
    public RuntimeException translate(
            ClientHttpResponse response,
            String provider,
            String operation,
            ErrorCode notFoundCode) {

        int status = statusOf(response);
        String body = readBodySafely(response);

        RuntimeException terminal =
                switch (status) {
                    case 401, 403 -> new ExternalApiException(
                            ErrorCode.AUTHENTICATION_ERROR,
                            provider,
                            status,
                            ("%s rejected the stored credentials. Verify the API key registered in"
                                            + " the macOS Keychain.")
                                    .formatted(provider),
                            "%s %s -> %d %s".formatted(provider, operation, status, body));
                    case 402 -> new com.cead.prospect.exception.CreditRiskException(
                            ("%s reported insufficient credits. No further calls were made. Top up"
                                            + " the account before retrying.")
                                    .formatted(provider),
                            "%s %s -> 402 %s".formatted(provider, operation, body));
                    case 404 -> new ResourceNotFoundException(
                            notFoundCode,
                            "%s reported that the requested resource does not exist.".formatted(provider),
                            "%s %s -> 404 %s".formatted(provider, operation, body));
                    case 429 -> new RateLimitException(
                            provider,
                            retryAfter(response),
                            "%s %s -> 429 %s".formatted(provider, operation, body));
                    case 451 -> new ExternalApiException(
                            ErrorCode.EXTERNAL_API_ERROR,
                            provider,
                            status,
                            ("%s blocked this request for legal/privacy reasons (GDPR). The"
                                            + " requested records cannot be retrieved.")
                                    .formatted(provider),
                            "%s %s -> 451 %s".formatted(provider, operation, body));
                    default -> new ExternalApiException(
                            ErrorCode.EXTERNAL_API_ERROR,
                            provider,
                            status,
                            "%s returned an unexpected error (HTTP %d).".formatted(provider, status),
                            "%s %s -> %d %s".formatted(provider, operation, status, body));
                };

        // 429 and 5xx are transient by nature; everything else will fail identically on a repeat.
        if (status == 429 || status >= 500) {
            return new RetryableCallException(
                    "%s %s failed with HTTP %d".formatted(provider, operation, status),
                    status == 429 ? retryAfter(response) : null,
                    terminal);
        }
        return terminal;
    }

    /**
     * Wraps a transport-level failure (connection refused, read timeout) as retryable. Nothing was
     * necessarily executed upstream, but nothing is guaranteed not to have been either — so callers
     * that spend money still pass {@link RetrySpec#never()}.
     */
    public RetryableCallException transportFailure(
            String provider, String operation, Exception cause) {
        return new RetryableCallException(
                "%s %s failed at transport level: %s"
                        .formatted(provider, operation, cause.getClass().getSimpleName()),
                null,
                new ExternalApiException(
                        ErrorCode.EXTERNAL_API_ERROR,
                        provider,
                        null,
                        "Could not reach %s. Check network connectivity.".formatted(provider),
                        LogSanitizer.sanitize(cause.getMessage())));
    }

    private int statusOf(ClientHttpResponse response) {
        try {
            return response.getStatusCode().value();
        } catch (IOException e) {
            return 0;
        }
    }

    private Duration retryAfter(ClientHttpResponse response) {
        String header = response.getHeaders().getFirst("Retry-After");
        if (header == null || header.isBlank()) {
            return null;
        }
        try {
            // Providers send either delta-seconds or an HTTP date; only the former is useful here.
            return Duration.ofSeconds(Long.parseLong(header.strip()));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String readBodySafely(ClientHttpResponse response) {
        try (InputStream body = response.getBody()) {
            byte[] bytes = body.readNBytes(MAX_BODY_CHARS);
            return LogSanitizer.sanitize(new String(bytes, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return "<unreadable body>";
        }
    }
}
