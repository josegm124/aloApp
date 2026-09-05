package com.cead.prospect.application.workflow;

import com.cead.prospect.domain.model.lusha.Prospect;
import com.cead.prospect.domain.model.mailchimp.MemberUpsertOutcome;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Decides whether a prospect can be sent to Mailchimp at all.
 *
 * <p>Filtering locally is not merely tidiness: Mailchimp rejects a malformed address with a 400,
 * and a batch of them wastes calls and pollutes the run's error counts with problems we could see
 * coming. Everything rejected here is still reported in the export, with the reason, so nothing
 * disappears silently.
 */
@Component
public class ImportCandidateValidator {

    /**
     * Deliberately permissive. The goal is to catch what is clearly broken — no {@code @}, spaces,
     * a missing domain — not to re-litigate RFC 5322. Mailchimp is the authority on what it will
     * accept; over-strict local rules would silently discard valid contacts the user paid to
     * reveal.
     */
    private static final Pattern PLAUSIBLE_EMAIL =
            Pattern.compile("^[^\\s@]+@[^\\s@.]+(\\.[^\\s@.]+)+$");

    private static final int MAX_EMAIL_LENGTH = 254;

    /** Returns null when the prospect is importable, or the reason it is not. */
    public String rejectionReason(Prospect prospect) {
        String email = prospect.email();

        if (email == null || email.isBlank()) {
            return prospect.revealed()
                    ? "Lusha holds no email address for this contact."
                    : "No email address: contact details were not revealed for this run.";
        }
        String trimmed = email.strip();
        if (trimmed.length() > MAX_EMAIL_LENGTH) {
            return "Email address is longer than %d characters.".formatted(MAX_EMAIL_LENGTH);
        }
        if (!PLAUSIBLE_EMAIL.matcher(trimmed).matches()) {
            return "Email address is not a valid address.";
        }
        if (prospect.hasError()) {
            return "Lusha reported an error for this contact: " + prospect.errorCode();
        }
        return null;
    }

    public boolean isImportable(Prospect prospect) {
        return rejectionReason(prospect) == null;
    }

    /** Normalises the address the way Mailchimp keys it: trimmed and lower-cased. */
    public String normalisedEmail(Prospect prospect) {
        return prospect.email() == null ? null : prospect.email().strip().toLowerCase(Locale.ROOT);
    }

    public MemberUpsertOutcome skipped(Prospect prospect, String reason) {
        return new MemberUpsertOutcome(
                prospect.email() == null ? "(no email)" : prospect.email(),
                MemberUpsertOutcome.ImportStatus.SKIPPED_INVALID,
                reason);
    }
}
