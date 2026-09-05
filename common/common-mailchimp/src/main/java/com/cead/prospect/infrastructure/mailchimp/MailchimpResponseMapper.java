package com.cead.prospect.infrastructure.mailchimp;

import com.cead.prospect.domain.model.mailchimp.AudienceSummary;
import com.cead.prospect.domain.model.mailchimp.CampaignStatistics;
import com.cead.prospect.domain.model.mailchimp.CampaignSummary;
import com.cead.prospect.domain.model.mailchimp.RecipientActivity;
import com.cead.prospect.infrastructure.mailchimp.dto.MailchimpDtos;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Translates Mailchimp wire types into this application's model.
 *
 * <p>Its own class, not a method on the HTTP adapter: transport concerns (auth, paging, retries) and
 * shape concerns (which field means what) change for different reasons and at different times.
 *
 * <p>Every accessor is null-tolerant. Mailchimp omits fields rather than sending zeros or empty
 * strings, and a missing {@code opens} block must produce a 0 in the spreadsheet, not a
 * {@code NullPointerException} halfway through an export.
 */
@Component
public class MailchimpResponseMapper {

    private final MailchimpAudienceMergeFields audienceMergeFields;

    public MailchimpResponseMapper(MailchimpAudienceMergeFields audienceMergeFields) {
        this.audienceMergeFields = audienceMergeFields;
    }

    public CampaignSummary toCampaignSummary(MailchimpDtos.Campaign dto) {
        MailchimpDtos.CampaignSettings settings = dto.settings();
        MailchimpDtos.CampaignRecipients recipients = dto.recipients();
        return new CampaignSummary(
                dto.id(),
                settings == null ? null : settings.title(),
                settings == null ? null : settings.subjectLine(),
                settings == null ? null : settings.previewText(),
                dto.type(),
                dto.status(),
                parseTimestamp(dto.createTime()),
                parseTimestamp(dto.sendTime()),
                intOrZero(dto.emailsSent()),
                recipients == null ? null : recipients.listId(),
                recipients == null ? null : recipients.listName(),
                dto.archiveUrl());
    }

    public CampaignStatistics toCampaignStatistics(MailchimpDtos.Report dto) {
        MailchimpDtos.Bounces bounces = dto.bounces();
        MailchimpDtos.Forwards forwards = dto.forwards();
        MailchimpDtos.Opens opens = dto.opens();
        MailchimpDtos.Clicks clicks = dto.clicks();
        MailchimpDtos.ListStats listStats = dto.listStats();
        MailchimpDtos.DeliveryStatus delivery = dto.deliveryStatus();

        return new CampaignStatistics(
                dto.id(),
                dto.campaignTitle(),
                dto.subjectLine(),
                dto.previewText(),
                dto.type(),
                dto.listId(),
                dto.listName(),
                parseTimestamp(dto.sendTime()),
                intOrZero(dto.emailsSent()),
                intOrZero(dto.abuseReports()),
                intOrZero(dto.unsubscribed()),
                bounces == null ? 0 : intOrZero(bounces.hardBounces()),
                bounces == null ? 0 : intOrZero(bounces.softBounces()),
                bounces == null ? 0 : intOrZero(bounces.syntaxErrors()),
                forwards == null ? 0 : intOrZero(forwards.forwardsCount()),
                forwards == null ? 0 : intOrZero(forwards.forwardsOpens()),
                opens == null ? 0 : intOrZero(opens.opensTotal()),
                opens == null ? 0 : intOrZero(opens.uniqueOpens()),
                opens == null ? 0.0 : doubleOrZero(opens.openRate()),
                opens == null ? null : parseTimestamp(opens.lastOpen()),
                clicks == null ? 0 : intOrZero(clicks.clicksTotal()),
                clicks == null ? 0 : intOrZero(clicks.uniqueClicks()),
                clicks == null ? 0 : intOrZero(clicks.uniqueSubscriberClicks()),
                clicks == null ? 0.0 : doubleOrZero(clicks.clickRate()),
                clicks == null ? null : parseTimestamp(clicks.lastClick()),
                listStats == null ? 0.0 : doubleOrZero(listStats.openRate()),
                listStats == null ? 0.0 : doubleOrZero(listStats.clickRate()),
                listStats == null ? 0.0 : doubleOrZero(listStats.unsubRate()),
                delivery == null ? null : delivery.status());
    }

    /**
     * Collapses a recipient's event list into per-recipient counts.
     *
     * <p>Mailchimp returns one entry per interaction; a spreadsheet wants one row per person. The
     * clicked URLs are kept (de-duplicated, order preserved) because "which link did they click" is
     * usually the point of the export.
     */
    public RecipientActivity toRecipientActivity(
            MailchimpDtos.EmailActivity dto, String campaignId, String campaignTitle) {

        int opens = 0;
        int clicks = 0;
        int bounces = 0;
        String bounceType = null;
        OffsetDateTime first = null;
        OffsetDateTime last = null;
        OffsetDateTime lastOpen = null;
        OffsetDateTime lastClick = null;
        LinkedHashSet<String> urls = new LinkedHashSet<>();

        List<MailchimpDtos.Activity> activities =
                dto.activity() == null ? List.of() : dto.activity();

        for (MailchimpDtos.Activity activity : activities) {
            String action = activity.action() == null ? "" : activity.action().toLowerCase();
            OffsetDateTime at = parseTimestamp(activity.timestamp());
            switch (action) {
                case "open" -> {
                    opens++;
                    if (at != null) {
                        lastOpen = (lastOpen == null || at.isAfter(lastOpen)) ? at : lastOpen;
                    }
                }
                case "click" -> {
                    clicks++;
                    if (activity.url() != null && !activity.url().isBlank()) {
                        urls.add(activity.url());
                    }
                    if (at != null) {
                        lastClick = (lastClick == null || at.isAfter(lastClick)) ? at : lastClick;
                    }
                }
                case "bounce" -> {
                    bounces++;
                    if (bounceType == null) {
                        bounceType = activity.type();
                    }
                }
                default -> {
                    // Unknown action types are counted in neither bucket but must not break the run.
                }
            }
            if (at != null) {
                first = (first == null || at.isBefore(first)) ? at : first;
                last = (last == null || at.isAfter(last)) ? at : last;
            }
        }

        return new RecipientActivity(
                dto.campaignId() == null ? campaignId : dto.campaignId(),
                campaignTitle,
                dto.listId(),
                dto.emailAddress(),
                dto.emailId(),
                opens,
                clicks,
                bounces,
                bounceType,
                first,
                last,
                lastOpen,
                lastClick,
                new ArrayList<>(urls));
    }

    public com.cead.prospect.domain.model.mailchimp.AutomationWorkflowSummary toAutomationWorkflowSummary(
            MailchimpDtos.CustomerJourney dto) {
        return new com.cead.prospect.domain.model.mailchimp.AutomationWorkflowSummary(
                dto.id() == null ? null : String.valueOf(dto.id()),
                dto.journeyName(),
                dto.status(),
                dto.listId(),
                dto.listName(),
                parseTimestamp(dto.createdAt()));
    }

    /**
     * Only steps with {@code step_type == "action-send_email"} carry an email; every other step
     * (a trigger, a delay, an if/else split, …) has no {@code actionDetails} and must not appear in
     * the result — {@code null} signals "not an email step" to the caller.
     *
     * @param workflowId the journey this step belongs to; the embedded email object carries no
     *     workflow id of its own, since it is structurally just a campaign
     */
    public com.cead.prospect.domain.model.mailchimp.AutomationEmailSummary toAutomationEmailSummary(
            MailchimpDtos.JourneyStep step, String workflowId) {
        if (step.actionDetails() == null || step.actionDetails().email() == null) {
            return null;
        }
        MailchimpDtos.JourneyStepEmail email = step.actionDetails().email();
        MailchimpDtos.CampaignSettings settings = email.settings();
        return new com.cead.prospect.domain.model.mailchimp.AutomationEmailSummary(
                email.id(),
                workflowId,
                settings == null ? null : settings.title(),
                settings == null ? null : settings.subjectLine(),
                email.status(),
                parseTimestamp(email.sendTime()),
                parseTimestamp(email.createTime()));
    }

    public AudienceSummary toAudienceSummary(MailchimpDtos.Audience dto) {
        return new AudienceSummary(
                dto.id(),
                dto.name(),
                dto.stats() == null ? 0 : intOrZero(dto.stats().memberCount()));
    }

    /**
     * Reads the standard {@code FNAME}/{@code LNAME}/{@code PHONE} merge tags, tolerating their
     * absence: an account that never collected a phone number simply has no {@code PHONE} key, which
     * must produce a blank cell, not an exception.
     */
    /**
     * @param listId the audience this member belongs to — required to know which {@code MMERGEn}
     *     tag (if any) actually means job title/industry for this specific list; see
     *     {@link MailchimpAudienceMergeFields}
     */
    public com.cead.prospect.domain.model.mailchimp.MailchimpMemberProfile toMemberProfile(
            MailchimpDtos.Member dto, String listId) {
        java.util.Map<String, Object> merge =
                dto.mergeFields() == null ? java.util.Map.of() : dto.mergeFields();
        String cargoTag = audienceMergeFields.cargoTag(listId);
        String industriaTag = audienceMergeFields.industriaTag(listId);
        return new com.cead.prospect.domain.model.mailchimp.MailchimpMemberProfile(
                dto.emailAddress(),
                mergeString(merge, "FNAME"),
                mergeString(merge, "LNAME"),
                mergeString(merge, "PHONE"),
                cargoTag == null ? null : mergeString(merge, cargoTag),
                industriaTag == null ? null : mergeString(merge, industriaTag));
    }

    private String mergeString(java.util.Map<String, Object> mergeFields, String tag) {
        Object value = mergeFields.get(tag);
        if (value == null) {
            return null;
        }
        String s = String.valueOf(value).strip();
        return s.isEmpty() ? null : s;
    }

    /** Newest campaign first — the order a person expects when opening the spreadsheet. */
    public Comparator<CampaignSummary> newestFirst() {
        return Comparator.comparing(
                        CampaignSummary::sendTime,
                        Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(
                        CampaignSummary::createTime,
                        Comparator.nullsLast(Comparator.reverseOrder()));
    }

    /**
     * Mailchimp sends ISO-8601 with an offset, but uses {@code ""} for "never happened" (an unsent
     * campaign, a campaign nobody opened). Both must become {@code null}, not an exception.
     */
    private OffsetDateTime parseTimestamp(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(raw);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private int intOrZero(Integer value) {
        return value == null ? 0 : value;
    }

    private double doubleOrZero(Double value) {
        return value == null ? 0.0 : value;
    }
}
