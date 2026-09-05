package com.cead.prospect.api.dto.common;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Which credentials are registered, and therefore which providers can be used right now.
 *
 * <p>Reports presence only. No credential value is ever included, and no external provider is
 * contacted to produce this answer, so calling it is always free.
 */
@Schema(
        name = "SecretStatusResponse",
        description =
                "Reports which credentials are registered in the macOS Keychain. Values are never"
                        + " returned. Calling this never contacts Mailchimp or Lusha and never"
                        + " consumes credits.")
public record SecretStatusResponse(
        @Schema(description = "True when every credential this service needs is registered.")
                boolean allConfigured,
        @Schema(description = "Per-credential detail.") List<SecretStatus> secrets) {

    @Schema(name = "SecretStatus", description = "Registration state of one credential.")
    public record SecretStatus(
            @Schema(description = "Logical credential name.", example = "MAILCHIMP_API_KEY")
                    String name,
            @Schema(description = "What the credential is for.") String description,
            @Schema(
                            description = "macOS Keychain account name to register it under.",
                            example = "mailchimp-api-key")
                    String keychainAccount,
            @Schema(description = "Whether it is currently present in the Keychain.")
                    boolean configured) {}
}
