package com.cead.prospect.domain.model.mailchimp;

import com.cead.prospect.domain.dedup.DeduplicableRecord;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * What one recipient did with one campaign, condensed from
 * {@code GET /reports/{campaign_id}/email-activity}.
 *
 * <p>Mailchimp returns an event list per recipient; this model collapses it into the counts an
 * analyst actually wants in a spreadsheet, while keeping the clicked URLs.
 *
 * <p>Implements {@link DeduplicableRecord} so the same deduplication strategies work here and on
 * Lusha prospects. Note the honest limitation on {@link #company()}: Mailchimp's email-activity
 * endpoint returns no company field, so the email domain is used as a stand-in and free-mail
 * domains are reported as {@code null} rather than pretending Gmail is a company.
 */
public record RecipientActivity(
        String campaignId,
        String campaignTitle,
        String listId,
        String emailAddress,
        String emailId,
        int opens,
        int clicks,
        int bounces,
        String bounceType,
        OffsetDateTime firstActivity,
        OffsetDateTime lastActivity,
        /** Most recent "open" event only, distinct from {@link #lastActivity} which mixes actions. */
        OffsetDateTime lastOpenAt,
        /** Most recent "click" event only, distinct from {@link #lastActivity} which mixes actions. */
        OffsetDateTime lastClickAt,
        List<String> clickedUrls)
        implements DeduplicableRecord {

    private static final List<String> FREE_MAIL_DOMAINS =
            List.of(
                    "gmail.com", "googlemail.com", "yahoo.com", "yahoo.com.mx", "hotmail.com",
                    "outlook.com", "live.com", "msn.com", "icloud.com", "me.com", "aol.com",
                    "proton.me", "protonmail.com", "gmx.com", "yandex.com", "zoho.com");

    public RecipientActivity {
        clickedUrls = clickedUrls == null ? List.of() : List.copyOf(clickedUrls);
    }

    @Override
    public String email() {
        return emailAddress;
    }

    /**
     * Mailchimp does not expose a company on this endpoint. The email domain is the only signal
     * available, so it is used — except for consumer mail providers, where it would produce a
     * meaningless "gmail.com" bucket that merges unrelated people.
     */
    @Override
    public String company() {
        String domain = domain();
        if (domain == null || FREE_MAIL_DOMAINS.contains(domain)) {
            return null;
        }
        return domain;
    }

    @Override
    public String domain() {
        if (emailAddress == null) {
            return null;
        }
        int at = emailAddress.lastIndexOf('@');
        if (at < 0 || at == emailAddress.length() - 1) {
            return null;
        }
        return emailAddress.substring(at + 1).toLowerCase(java.util.Locale.ROOT);
    }

    /** Mailchimp campaign reports carry no phone number. */
    @Override
    public String phone() {
        return null;
    }

    public boolean opened() {
        return opens > 0;
    }

    public boolean clicked() {
        return clicks > 0;
    }
}
