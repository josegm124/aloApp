package com.cead.prospect.domain.model.lusha;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A category of personal data that Lusha can unlock, and charge for.
 *
 * <p>This enum is the spending dial. Search returns non-personal previews for free-ish (one search
 * charge per result); each field named here is billed separately per contact when revealed. Asking
 * for both when only email is needed roughly doubles the bill, which is why the caller must state
 * this explicitly rather than getting a default.
 */
@Schema(
        name = "RevealField",
        description =
                "A category of contact data to unlock from Lusha. EACH ONE IS BILLED SEPARATELY PER"
                        + " CONTACT. Request only what is needed.")
public enum RevealField {

    @Schema(description = "Work and personal email addresses. Billed per contact revealed.")
    EMAILS,

    @Schema(description = "Mobile and direct phone numbers. Billed per contact revealed.")
    PHONES;

    /** The token Lusha expects in the {@code reveal} array. */
    public String wireValue() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}
