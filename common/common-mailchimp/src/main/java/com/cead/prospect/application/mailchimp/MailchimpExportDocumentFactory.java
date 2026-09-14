package com.cead.prospect.application.mailchimp;

import com.cead.prospect.domain.dedup.DeduplicationField;
import com.cead.prospect.domain.execution.ExecutionContext;
import com.cead.prospect.domain.export.ExportColumn;
import com.cead.prospect.domain.export.ExportDocument;
import com.cead.prospect.domain.export.ExportSubdirectory;
import com.cead.prospect.domain.model.mailchimp.CampaignStatistics;
import com.cead.prospect.domain.model.mailchimp.MailchimpMemberProfile;
import com.cead.prospect.domain.model.mailchimp.RecipientActivity;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * Decides what a Mailchimp export spreadsheet looks like.
 *
 * <p>Split from the use case so that "which columns does the business want" can change without
 * touching orchestration, and so the layout is unit-testable on its own.
 *
 * <p>One document = one campaign. The primary sheet ("Contacts") uses the canonical,
 * business-facing schema (Spanish headers, since that is what a human reader of these files
 * expects); a "Campaign Summary" sheet carries the aggregate metrics already fetched for that
 * campaign; an "Execution" metadata sheet (added by {@code ExcelExportService}) records how the
 * file was produced.
 *
 * <p>{@code Nombre}, {@code Teléfono}, {@code Cargo} and {@code Industria} come from the audience's
 * Mailchimp merge fields, fetched once per campaign and matched by email — see
 * {@code ExportMailchimpCampaignsUseCase#fetchMemberProfiles} and {@link MailchimpMemberProfile} for
 * exactly which tags. {@code BD} is the campaign's Mailchimp audience name, likewise already
 * fetched. {@code Herramienta} has no known source at all (not even a custom merge field verified
 * against this account), so it stays blank rather than guessed. {@code Estado} is likewise a
 * constant "Nuevo": there is no implemented source (CRM, call log) that could ever justify "Ya
 * llamado", so inventing that distinction would be a lie the spreadsheet tells silently.
 */
@Component
public class MailchimpExportDocumentFactory {

    private final java.time.Clock clock;

    /**
     * Explicitly common-core's own {@code clock} (JVM-default-zone), never common-platform's
     * {@code platformClock} (UTC): the generated-date stamped into a document should read in
     * whoever's running this tool's own local time. In a context where both beans are present (a
     * product *LambdaContext that also loads common-platform's AWS/entitlement/usage beans), this
     * already resolved to the right bean via Spring's by-name tiebreak on the matching {@code
     * clock} parameter name - this qualifier makes that explicit instead of relying on the
     * parameter happening to be named identically to the bean.
     */
    public MailchimpExportDocumentFactory(@Qualifier("clock") java.time.Clock clock) {
        this.clock = clock;
    }

    private static final List<ExportColumn<CampaignStatistics>> CAMPAIGN_SUMMARY_COLUMNS =
            List.of(
                    ExportColumn.of("Campaign ID", CampaignStatistics::campaignId),
                    ExportColumn.of("Campaign Title", CampaignStatistics::campaignTitle),
                    ExportColumn.of("Subject Line", CampaignStatistics::subjectLine),
                    ExportColumn.of("Audience ID", CampaignStatistics::listId),
                    ExportColumn.of("Audience Name", CampaignStatistics::listName),
                    ExportColumn.of("Send Time", CampaignStatistics::sendTime),
                    ExportColumn.of("Delivery Status", CampaignStatistics::deliveryStatus),
                    ExportColumn.of("Emails Sent", CampaignStatistics::emailsSent),
                    ExportColumn.of("Opens (Unique)", CampaignStatistics::uniqueOpens),
                    ExportColumn.of("Open Rate", CampaignStatistics::openRate),
                    ExportColumn.of("Clicks (Unique)", CampaignStatistics::uniqueClicks),
                    ExportColumn.of("Click Rate", CampaignStatistics::clickRate),
                    ExportColumn.of("Bounces (Total)", CampaignStatistics::totalBounces),
                    ExportColumn.of("Unsubscribed", CampaignStatistics::unsubscribed));

    /**
     * The canonical, user-facing contact schema. Headers are the ones a business user reads;
     * internal field names (see the class javadoc) stay in English in the domain model.
     *
     * <p>Built per campaign (not a static field): {@code BD} closes over the campaign's audience
     * name, and {@code Nombre}/{@code Teléfono} close over that campaign's member-profile lookup.
     *
     * @param memberProfiles the campaign's audience, keyed by lower-cased email; empty when
     *     recipient activity was not fetched (in which case there is nothing to match against
     *     anyway)
     */
    private List<ExportColumn<RecipientActivity>> contactColumns(
            CampaignStatistics campaign, Map<String, MailchimpMemberProfile> memberProfiles) {
        String audience =
                campaign.listName() != null && !campaign.listName().isBlank()
                        ? campaign.listName()
                        : campaign.listId(); // fall back to the raw audience id if Mailchimp sent no name

        return List.of(
                ExportColumn.of("Campaign ID", RecipientActivity::campaignId),
                ExportColumn.of("Campaign Name", RecipientActivity::campaignTitle),
                ExportColumn.of("Nombre", r -> profileOf(memberProfiles, r).map(MailchimpMemberProfile::fullName).orElse(null)),
                ExportColumn.of("Email", RecipientActivity::emailAddress),
                ExportColumn.of("Teléfono", r -> profileOf(memberProfiles, r).map(MailchimpMemberProfile::phone).orElse(null)),
                ExportColumn.of("Cargo", r -> profileOf(memberProfiles, r).map(MailchimpMemberProfile::jobTitle).orElse(null)),
                ExportColumn.of("Empresa", RecipientActivity::company),
                ExportColumn.of("Industria", r -> profileOf(memberProfiles, r).map(MailchimpMemberProfile::industry).orElse(null)),
                // The Mailchimp audience (list) this campaign was sent to — real, already fetched,
                // same for every row of a regular campaign.
                ExportColumn.<RecipientActivity>of("BD", r -> audience),
                ExportColumn.<RecipientActivity>of("Herramienta", r -> null), // no standard Mailchimp field
                ExportColumn.of("¿Abrió?", r -> r.opened() ? "Sí" : "No"),
                ExportColumn.of("¿Clickeó?", r -> r.clicked() ? "Sí" : "No"),
                ExportColumn.of("Open Count", RecipientActivity::opens),
                ExportColumn.of("Click Count", RecipientActivity::clicks),
                ExportColumn.of("Fecha apertura", RecipientActivity::lastOpenAt),
                ExportColumn.of("Fecha click", RecipientActivity::lastClickAt),
                // Constant: no implemented source (no CRM/call log) can ever justify "Ya llamado".
                ExportColumn.of("Estado", r -> "Nuevo"),
                ExportColumn.of("Last Activity At", RecipientActivity::lastActivity));
    }

    private java.util.Optional<MailchimpMemberProfile> profileOf(
            Map<String, MailchimpMemberProfile> memberProfiles, RecipientActivity recipient) {
        if (recipient.emailAddress() == null) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.ofNullable(
                memberProfiles.get(recipient.emailAddress().toLowerCase(Locale.ROOT)));
    }

    /**
     * Builds the export document for a single campaign.
     *
     * @param memberProfiles the campaign's audience keyed by lower-cased email, used to fill in
     *     Nombre/Teléfono; pass {@code Map.of()} when it was not fetched
     */
    public ExportDocument build(
            ExecutionContext context,
            MailchimpExportCommand command,
            CampaignStatistics campaign,
            List<RecipientActivity> recipients,
            int duplicatesRemoved,
            int recordsWithoutDeduplicationKey,
            Map<String, MailchimpMemberProfile> memberProfiles) {

        String baseName = "mailchimp_campaign_%s_%s".formatted(campaign.campaignId(), campaign.campaignTitle());

        // One folder per day, one subfolder per Mailchimp audience — requested so files from
        // different runs and different audiences never land mixed together in one flat directory.
        String today =
                java.time.LocalDate.now(clock).format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE);
        String audienceFolder =
                campaign.listName() != null && !campaign.listName().isBlank()
                        ? campaign.listName()
                        : (campaign.listId() != null ? campaign.listId() : "sin-audiencia");

        ExportDocument.Builder builder =
                ExportDocument.builder(baseName, ExportSubdirectory.MAILCHIMP)
                        .pathSegments(List.of(today, audienceFolder))
                        .sheet(
                                "Contacts",
                                contactColumns(campaign, memberProfiles),
                                recipients == null ? List.of() : recipients)
                        .sheet("Campaign Summary", CAMPAIGN_SUMMARY_COLUMNS, List.of(campaign));

        builder.metadata("executionId", context.executionId())
                .metadata("operation", context.operation())
                .metadata("generatedAt", java.time.OffsetDateTime.now())
                .metadata("source", "Mailchimp Marketing API v3")
                .metadata("campaignId", campaign.campaignId())
                .metadata("campaignTitle", campaign.campaignTitle())
                .metadata("includedRecipientActivity", recipients != null)
                .metadata("deduplicateBy", command.deduplicateBy());

        if (command.deduplicateBy() != DeduplicationField.NONE) {
            builder.metadata("duplicatesRemoved", duplicatesRemoved)
                    .metadata("recordsWithoutDeduplicationKey", recordsWithoutDeduplicationKey);
        }

        return builder.build();
    }
}
