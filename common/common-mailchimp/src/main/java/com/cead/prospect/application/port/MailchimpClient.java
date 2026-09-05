package com.cead.prospect.application.port;

import com.cead.prospect.domain.model.mailchimp.AudienceSummary;
import com.cead.prospect.domain.model.mailchimp.AutomationEmailSummary;
import com.cead.prospect.domain.model.mailchimp.AutomationWorkflowSummary;
import com.cead.prospect.domain.model.mailchimp.CampaignQuery;
import com.cead.prospect.domain.model.mailchimp.CampaignStatistics;
import com.cead.prospect.domain.model.mailchimp.CampaignSummary;
import com.cead.prospect.domain.model.mailchimp.MailchimpMemberProfile;
import com.cead.prospect.domain.model.mailchimp.MemberUpsert;
import com.cead.prospect.domain.model.mailchimp.MemberUpsertOutcome;
import com.cead.prospect.domain.model.mailchimp.RecipientActivity;
import java.util.List;
import java.util.Optional;

/**
 * Outbound port for Mailchimp.
 *
 * <p>Expressed entirely in this application's own model. Nothing here leaks Mailchimp's wire format,
 * its pagination, its authentication scheme, or its error bodies — those live in the adapter, so a
 * use case can be tested against a hand-written stub with no HTTP involved.
 *
 * <p>Credentials are deliberately absent from every signature: the adapter resolves them through
 * {@link SecretProvider}, so the application layer never handles a key.
 */
public interface MailchimpClient {

    /**
     * Lists campaigns matching the query, following pagination to the end (bounded by
     * configuration).
     */
    List<CampaignSummary> listCampaigns(CampaignQuery query);

    /**
     * Fetches the aggregate report for one sent campaign.
     *
     * @throws com.cead.prospect.exception.ResourceNotFoundException if the campaign does not exist
     */
    CampaignStatistics fetchReport(String campaignId);

    /**
     * Fetches per-recipient activity for one campaign, following pagination.
     *
     * <p>Returns an empty list when the campaign has no activity yet; that is a normal outcome, not
     * an error.
     */
    List<RecipientActivity> fetchRecipientActivity(String campaignId, String campaignTitle);

    /** Lists the account's audiences. */
    List<AudienceSummary> listAudiences();

    /** Finds an audience by its exact name (case-insensitive), if one already exists. */
    Optional<AudienceSummary> findAudienceByName(String name);

    /**
     * Creates a brand-new audience (list) with this name, using this account's configured contact
     * and campaign-default fields.
     *
     * <p>Never retried: unlike a read or the idempotent member upsert, a repeated call after a
     * transient failure could create two audiences with the same name.
     *
     * @throws com.cead.prospect.exception.ConfigurationException if
     *     {@code app.mailchimp.audience-defaults} is not fully set
     */
    AudienceSummary createAudience(String name);

    /**
     * Creates an empty draft campaign — no content, no send — targeting the given audience.
     *
     * <p>Never retried, for the same reason as {@link #createAudience}.
     *
     * @throws com.cead.prospect.exception.ResourceNotFoundException if {@code listId} does not exist
     */
    CampaignSummary createDraftCampaign(String listId, String campaignName);

    /**
     * Lists the account's automation (customer journey / classic automation) workflows.
     *
     * <p>These are never returned by {@link #listCampaigns}; automation emails live in a separate
     * part of Mailchimp's data model, reached only through this and {@link #listAutomationEmails}.
     */
    List<AutomationWorkflowSummary> listAutomations();

    /**
     * Lists the emails inside one automation workflow.
     *
     * <p>Each returned email's id is a valid {@code campaign_id} for {@link #fetchReport} and
     * {@link #fetchRecipientActivity} — Mailchimp's Reports API does not distinguish an automation
     * email from a regular campaign once you have its id.
     *
     * @throws com.cead.prospect.exception.ResourceNotFoundException if the workflow does not exist
     */
    List<AutomationEmailSummary> listAutomationEmails(String workflowId);

    /**
     * Fetches profile data (name, phone, and other merge fields) for every member of one audience,
     * following pagination.
     *
     * <p>One call per campaign, not per recipient: {@code GET /reports/{id}/email-activity} carries
     * no name or phone, but the audience's member list does. Fetching the whole audience once and
     * matching by email is what keeps this an O(1) extra request instead of O(recipients).
     */
    List<MailchimpMemberProfile> listMembers(String listId);

    /**
     * Creates or refreshes one contact in an audience.
     *
     * <p>Implementations must use an idempotent upsert so that re-running an import cannot create a
     * duplicate. Never throws for a per-contact rejection: those come back as a
     * {@link MemberUpsertOutcome} so one bad address cannot abort a whole batch.
     */
    MemberUpsertOutcome upsertMember(String listId, MemberUpsert member);
}
