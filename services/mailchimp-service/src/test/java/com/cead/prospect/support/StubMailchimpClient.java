package com.cead.prospect.support;

import com.cead.prospect.application.port.MailchimpClient;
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
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Hand-written {@link MailchimpClient} stub.
 *
 * <p>Preferred over a mocking framework here because these tests care about orchestration across
 * many calls — which campaigns were asked for, in what order, and what happens when one of them
 * fails. Expressing that as recorded calls and per-id behaviour reads far better than a pile of
 * {@code when(...).thenReturn(...)}.
 */
public class StubMailchimpClient implements MailchimpClient {

    private final List<CampaignSummary> campaigns = new ArrayList<>();
    private final Map<String, Function<String, CampaignStatistics>> reports = new LinkedHashMap<>();
    private final Map<String, List<RecipientActivity>> activity = new LinkedHashMap<>();
    private final List<AudienceSummary> audiences = new ArrayList<>();
    private final Map<String, List<MailchimpMemberProfile>> members = new LinkedHashMap<>();
    private final List<MemberUpsert> upserted = new ArrayList<>();
    private final List<AutomationWorkflowSummary> automations = new ArrayList<>();
    private final Map<String, List<AutomationEmailSummary>> automationEmails = new LinkedHashMap<>();

    private Function<MemberUpsert, MemberUpsertOutcome> upsertBehaviour =
            m -> new MemberUpsertOutcome(m.email(), MemberUpsertOutcome.ImportStatus.CREATED, null);

    private final List<AudienceSummary> createdAudiences = new ArrayList<>();
    private final List<CampaignSummary> createdCampaigns = new ArrayList<>();
    private Function<String, AudienceSummary> createAudienceBehaviour =
            name -> new AudienceSummary("new-audience-" + (createdAudiences.size() + 1), name, 0);
    private BiFunction<String, String, CampaignSummary> createCampaignBehaviour =
            (listId, title) ->
                    new CampaignSummary(
                            "new-campaign-" + (createdCampaigns.size() + 1),
                            title,
                            null,
                            null,
                            "regular",
                            "save",
                            OffsetDateTime.parse("2026-08-01T10:00:00Z"),
                            null,
                            0,
                            listId,
                            "Main",
                            null);

    public final List<String> reportCalls = new ArrayList<>();
    public final List<String> activityCalls = new ArrayList<>();

    public StubMailchimpClient withSentCampaign(String id, String title) {
        campaigns.add(
                new CampaignSummary(
                        id, title, "subject " + id, null, "regular", "sent",
                        OffsetDateTime.parse("2026-08-01T10:00:00Z"),
                        OffsetDateTime.parse("2026-08-02T10:00:00Z"),
                        100, "L1", "Main", null));
        reports.put(id, cid -> statistics(cid, title));
        return this;
    }

    public StubMailchimpClient withDraftCampaign(String id, String title) {
        campaigns.add(
                new CampaignSummary(
                        id, title, null, null, "regular", "save",
                        OffsetDateTime.parse("2026-08-01T10:00:00Z"), null, 0, "L1", "Main", null));
        return this;
    }

    public StubMailchimpClient withFailingReport(String id, RuntimeException failure) {
        reports.put(
                id,
                cid -> {
                    throw failure;
                });
        return this;
    }

    public StubMailchimpClient withActivity(String campaignId, RecipientActivity... rows) {
        activity.put(campaignId, List.of(rows));
        return this;
    }

    public StubMailchimpClient withAudience(String id, String name, int memberCount) {
        audiences.add(new AudienceSummary(id, name, memberCount));
        return this;
    }

    public StubMailchimpClient withMembers(String listId, MailchimpMemberProfile... profiles) {
        members.put(listId, List.of(profiles));
        return this;
    }

    public StubMailchimpClient withAutomation(String id, String title, String status) {
        automations.add(
                new AutomationWorkflowSummary(
                        id, title, status, "L1", "Main", OffsetDateTime.parse("2026-08-01T10:00:00Z")));
        return this;
    }

    /** Also registers a report, like {@link #withSentCampaign}, so an export can be run directly. */
    public StubMailchimpClient withAutomationEmail(
            String workflowId, String emailId, String title, String subjectLine) {
        automationEmails
                .computeIfAbsent(workflowId, k -> new ArrayList<>())
                .add(
                        new AutomationEmailSummary(
                                emailId, workflowId, title, subjectLine, "sent",
                                OffsetDateTime.parse("2026-08-02T10:00:00Z"),
                                OffsetDateTime.parse("2026-08-01T10:00:00Z")));
        reports.put(emailId, cid -> statistics(cid, title));
        return this;
    }

    public StubMailchimpClient withUpsertBehaviour(
            Function<MemberUpsert, MemberUpsertOutcome> behaviour) {
        this.upsertBehaviour = behaviour;
        return this;
    }

    public List<MemberUpsert> upsertedMembers() {
        return List.copyOf(upserted);
    }

    public StubMailchimpClient withCreateAudienceBehaviour(Function<String, AudienceSummary> behaviour) {
        this.createAudienceBehaviour = behaviour;
        return this;
    }

    public StubMailchimpClient withCreateCampaignBehaviour(
            BiFunction<String, String, CampaignSummary> behaviour) {
        this.createCampaignBehaviour = behaviour;
        return this;
    }

    public List<AudienceSummary> createdAudiences() {
        return List.copyOf(createdAudiences);
    }

    public List<CampaignSummary> createdCampaigns() {
        return List.copyOf(createdCampaigns);
    }

    public static CampaignStatistics statistics(String id, String title) {
        return new CampaignStatistics(
                id, title, "subject " + id, null, "regular", "L1", "Main",
                OffsetDateTime.parse("2026-08-02T10:00:00Z"),
                100, 1, 2, 3, 4, 0, 0, 0, 80, 50, 0.5,
                OffsetDateTime.parse("2026-08-03T10:00:00Z"),
                12, 9, 8, 0.08, null, 0.4, 0.07, 0.01, "delivered");
    }

    @Override
    public List<CampaignSummary> listCampaigns(CampaignQuery query) {
        return campaigns.stream()
                .filter(c -> query.status() == null || query.status().equalsIgnoreCase(c.status()))
                .limit(query.maxCampaigns() == null ? Long.MAX_VALUE : query.maxCampaigns())
                .toList();
    }

    @Override
    public CampaignStatistics fetchReport(String campaignId) {
        reportCalls.add(campaignId);
        Function<String, CampaignStatistics> supplier = reports.get(campaignId);
        if (supplier == null) {
            throw new com.cead.prospect.exception.ResourceNotFoundException(
                    com.cead.prospect.exception.ErrorCode.CAMPAIGN_NOT_FOUND,
                    "no such campaign",
                    "stub has no report for " + campaignId);
        }
        return supplier.apply(campaignId);
    }

    @Override
    public List<RecipientActivity> fetchRecipientActivity(String campaignId, String campaignTitle) {
        activityCalls.add(campaignId);
        return activity.getOrDefault(campaignId, List.of());
    }

    @Override
    public List<AudienceSummary> listAudiences() {
        return List.copyOf(audiences);
    }

    @Override
    public Optional<AudienceSummary> findAudienceByName(String name) {
        return audiences.stream()
                .filter(a -> a.name() != null && a.name().equalsIgnoreCase(name))
                .findFirst();
    }

    @Override
    public AudienceSummary createAudience(String name) {
        AudienceSummary created = createAudienceBehaviour.apply(name);
        createdAudiences.add(created);
        audiences.add(created);
        return created;
    }

    @Override
    public CampaignSummary createDraftCampaign(String listId, String campaignName) {
        CampaignSummary created = createCampaignBehaviour.apply(listId, campaignName);
        createdCampaigns.add(created);
        campaigns.add(created);
        return created;
    }

    @Override
    public List<MailchimpMemberProfile> listMembers(String listId) {
        return members.getOrDefault(listId, List.of());
    }

    @Override
    public List<AutomationWorkflowSummary> listAutomations() {
        return List.copyOf(automations);
    }

    @Override
    public List<AutomationEmailSummary> listAutomationEmails(String workflowId) {
        if (!automationEmails.containsKey(workflowId)) {
            throw new com.cead.prospect.exception.ResourceNotFoundException(
                    com.cead.prospect.exception.ErrorCode.AUTOMATION_NOT_FOUND,
                    "no such workflow",
                    "stub has no workflow " + workflowId);
        }
        return List.copyOf(automationEmails.get(workflowId));
    }

    @Override
    public MemberUpsertOutcome upsertMember(String listId, MemberUpsert member) {
        upserted.add(member);
        return upsertBehaviour.apply(member);
    }
}
