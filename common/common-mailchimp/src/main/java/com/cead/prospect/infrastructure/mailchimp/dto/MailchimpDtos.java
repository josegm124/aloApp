package com.cead.prospect.infrastructure.mailchimp.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import java.util.List;

/**
 * Wire-format types for the Mailchimp Marketing API v3.
 *
 * <p>Field names and nesting mirror the official OpenAPI description exactly; nothing here is
 * invented. They are kept in one file, package-scoped to the adapter, precisely because they are
 * <em>not</em> part of this application's model: they exist only long enough for
 * {@code MailchimpResponseMapper} to translate them into the domain records.
 *
 * <p>Every type ignores unknown properties, so Mailchimp adding a field never breaks a running
 * export. Numeric wrappers are boxed because Mailchimp omits fields rather than sending zeros.
 */
public final class MailchimpDtos {

    private MailchimpDtos() {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CampaignListResponse(List<Campaign> campaigns, Integer totalItems) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Campaign(
            String id,
            Integer webId,
            String type,
            String createTime,
            String archiveUrl,
            String status,
            Integer emailsSent,
            String sendTime,
            CampaignSettings settings,
            CampaignRecipients recipients) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CampaignSettings(String subjectLine, String previewText, String title) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CampaignRecipients(String listId, String listName, Integer recipientCount) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Report(
            String id,
            String campaignTitle,
            String type,
            String listId,
            String listName,
            String subjectLine,
            String previewText,
            Integer emailsSent,
            Integer abuseReports,
            Integer unsubscribed,
            String sendTime,
            Bounces bounces,
            Forwards forwards,
            Opens opens,
            Clicks clicks,
            ListStats listStats,
            DeliveryStatus deliveryStatus) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Bounces(Integer hardBounces, Integer softBounces, Integer syntaxErrors) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Forwards(Integer forwardsCount, Integer forwardsOpens) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Opens(
            Integer opensTotal, Integer uniqueOpens, Double openRate, String lastOpen) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Clicks(
            Integer clicksTotal,
            Integer uniqueClicks,
            Integer uniqueSubscriberClicks,
            Double clickRate,
            String lastClick) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ListStats(
            Double subRate, Double unsubRate, Double openRate, Double clickRate) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DeliveryStatus(Boolean enabled, String status) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record EmailActivityResponse(
            List<EmailActivity> emails, String campaignId, Integer totalItems) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record EmailActivity(
            String campaignId,
            String listId,
            String emailId,
            String emailAddress,
            List<Activity> activity) {}

    /** One recorded interaction. {@code action} is "open", "click" or "bounce". */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Activity(String action, String type, String timestamp, String url, String ip) {}

    /**
     * Response for {@code GET /customer-journeys/journeys} — the modern "Customer Journey" builder,
     * which is what {@code workflow_id}/"automation" means in practice for an account created after
     * Mailchimp's classic Automations UI was retired. (The classic {@code GET /automations} API
     * still exists and was tried first; on every real account checked it returned an empty list,
     * while every real workflow lived here instead — see {@code MailchimpHttpClient} for the
     * follow-up call this drives.)
     */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CustomerJourneyListResponse(List<CustomerJourney> journeys, Integer totalItems) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CustomerJourney(
            Long id, String journeyName, String status, String listId, String listName, String createdAt) {}

    /**
     * Response for {@code GET /customer-journeys/journeys/{journey_id}/steps}. Only steps with
     * {@code step_type == "action-send_email"} carry an email; every other step type (a trigger, a
     * delay, an if/else split, …) has {@code actionDetails == null} and is filtered out by the
     * mapper.
     */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record JourneyStepListResponse(List<JourneyStep> steps, Integer totalItems) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record JourneyStep(String stepType, JourneyStepActionDetails actionDetails) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record JourneyStepActionDetails(JourneyStepEmail email) {}

    /**
     * The email a "send email" journey step fires. This is, structurally, a full Mailchimp Campaign
     * object of {@code type == "automation-email"} embedded inline — its {@code id} is the same kind
     * of id {@code GET /campaigns/{id}} would return, and it works identically as a
     * {@code campaign_id} against {@code /reports/{id}} and {@code /reports/{id}/email-activity}.
     * Only the fields this application reads are declared.
     */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record JourneyStepEmail(
            String id, String status, String createTime, String sendTime, CampaignSettings settings) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AudienceListResponse(List<Audience> lists, Integer totalItems) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Audience(String id, String name, AudienceStats stats) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AudienceStats(Integer memberCount) {}

    /** Response for {@code GET /lists/{list_id}/members}. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MemberListResponse(List<Member> members, Integer totalItems) {}

    /**
     * {@code merge_fields} is a free-form, per-account-configurable JSON object — Mailchimp does not
     * document a fixed shape for it, so it is parsed as a raw map rather than a typed record. Only
     * the well-known standard tags ({@code FNAME}/{@code LNAME}/{@code PHONE}) are ever read out of
     * it; see {@code MailchimpResponseMapper}.
     */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Member(String emailAddress, java.util.Map<String, Object> mergeFields) {}

    /**
     * Request body for {@code PUT /lists/{list_id}/members/{subscriber_hash}}.
     *
     * <p>{@code statusIfNew} is what makes this an upsert: an existing contact keeps its current
     * subscription status, so re-running an import never resurrects someone who unsubscribed.
     */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MemberUpsertRequest(
            String emailAddress,
            String statusIfNew,
            java.util.Map<String, Object> mergeFields,
            List<String> tags) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MemberResponse(
            String id, String emailAddress, String status, String uniqueEmailId) {}

    /**
     * Mailchimp's error body (an IETF "problem detail" document).
     *
     * <p>{@code errors} carries per-field detail for 400s, which is the most actionable part of a
     * rejected import.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProblemDetail(
            String type,
            String title,
            Integer status,
            String detail,
            String instance,
            List<FieldProblem> errors) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FieldProblem(String field, String message) {}

    /** Request body for {@code POST /lists}. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AudienceCreateRequest(
            String name,
            Contact contact,
            String permissionReminder,
            Boolean emailTypeOption,
            CampaignDefaults campaignDefaults) {}

    /** Mailchimp's required postal address for an audience (CAN-SPAM compliance footer). */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Contact(
            String company, String address1, String city, String state, String zip, String country) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CampaignDefaults(String fromName, String fromEmail, String subject, String language) {}

    /**
     * Request body for {@code POST /campaigns}. Deliberately minimal: {@code type} plus the target
     * audience plus a {@code title} is enough to create an empty draft, no content and nothing sent.
     */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CampaignCreateRequest(
            String type, CampaignCreateRecipients recipients, CampaignCreateSettings settings) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CampaignCreateRecipients(String listId) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CampaignCreateSettings(String title) {}
}
