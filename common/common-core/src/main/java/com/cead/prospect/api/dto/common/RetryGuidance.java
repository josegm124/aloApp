package com.cead.prospect.api.dto.common;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Tells the caller what, if anything, is worth doing after a failure.
 *
 * <p>An enum rather than a {@code retryable} boolean: "true" would not say whether the caller
 * should change the request, wait, or give up — and for Lusha the difference between those is
 * money.
 */
@Schema(
        description =
                "What the caller should do after this error. Chosen so an automated client never "
                        + "retries an operation that cannot succeed or that would waste credits.")
public enum RetryGuidance {

    @Schema(description = "Do not retry. The request will fail the same way until a human acts.")
    DO_NOT_RETRY,

    @Schema(description = "Fix the request as described in the message or fieldErrors, then retry.")
    FIX_REQUEST_AND_RETRY,

    @Schema(description = "The request was valid but the provider is busy. Wait, then retry unchanged.")
    RETRY_AFTER_DELAY,

    @Schema(description = "A transient failure. Retrying the same request may succeed.")
    RETRY_SAFE
}
