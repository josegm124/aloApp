package com.cead.prospect.api.dto.common;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/**
 * The single error shape returned by every endpoint.
 *
 * <p>It never contains a stack trace, a credential, or provider internals. The {@code executionId}
 * is the link to the {@code execution.log} entries for the failed run, which is how a failure is
 * diagnosed in an application that stores nothing.
 */
@Schema(
        name = "ApiErrorResponse",
        description = "Uniform error payload. Branch on `code`, not on `message`.")
public record ApiErrorResponse(
        @Schema(
                        description =
                                "Correlation id of the failed execution. Use it to find the matching"
                                        + " lines in execution.log.",
                        example = "9d1f7c2e-8b1a-4a76-9a2f-3c5e6d7f8a90")
                String executionId,
        @Schema(
                        description = "Stable machine-readable error category.",
                        example = "VALIDATION_ERROR")
                String code,
        @Schema(
                        description = "Human-readable explanation, safe to show to a user.",
                        example = "At least one Lusha filter must be supplied.")
                String message,
        @Schema(description = "What to do next.") RetryGuidance retryGuidance,
        @Schema(description = "Which system failed, when the failure came from outside.",
                        example = "LUSHA")
                String provider,
        @Schema(
                        description = "HTTP status returned by the external provider, when applicable.",
                        example = "429")
                Integer providerHttpStatus,
        @Schema(description = "Per-field problems, present only for validation failures.")
                List<FieldError> fieldErrors,
        @Schema(description = "UTC instant the error was produced.") Instant timestamp) {

    @Schema(name = "FieldError", description = "One invalid field in the submitted request.")
    public record FieldError(
            @Schema(description = "JSON path of the offending field.", example = "pagination.size")
                    String field,
            @Schema(description = "Why it was rejected.", example = "must be between 10 and 100")
                    String reason) {}

    public static ApiErrorResponse of(
            String executionId, String code, String message, RetryGuidance guidance) {
        return new ApiErrorResponse(
                executionId, code, message, guidance, null, null, null, Instant.now());
    }
}
