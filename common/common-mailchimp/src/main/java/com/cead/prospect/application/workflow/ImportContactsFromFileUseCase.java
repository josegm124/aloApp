package com.cead.prospect.application.workflow;

import com.cead.prospect.application.port.ExportService;
import com.cead.prospect.application.port.ContactsWorkbookReader;
import com.cead.prospect.application.port.MailchimpClient;
import com.cead.prospect.domain.dedup.DeduplicationResult;
import com.cead.prospect.domain.dedup.Deduplicator;
import com.cead.prospect.domain.execution.ExecutionContext;
import com.cead.prospect.domain.execution.ExecutionStatus;
import com.cead.prospect.domain.execution.Operation;
import com.cead.prospect.domain.execution.Provider;
import com.cead.prospect.domain.execution.Stage;
import com.cead.prospect.domain.export.ExportSubdirectory;
import com.cead.prospect.domain.export.ExportedFile;
import com.cead.prospect.domain.model.lusha.Prospect;
import com.cead.prospect.domain.model.mailchimp.AudienceSummary;
import com.cead.prospect.domain.model.mailchimp.CampaignSummary;
import com.cead.prospect.domain.model.mailchimp.MemberUpsert;
import com.cead.prospect.domain.model.mailchimp.MemberUpsertOutcome;
import com.cead.prospect.exception.ErrorCode;
import com.cead.prospect.exception.ProspectAutomationException;
import com.cead.prospect.exception.ValidationException;
import com.cead.prospect.infrastructure.export.ExportPathResolver;
import com.cead.prospect.infrastructure.logging.ExecutionLogger;
import com.cead.prospect.infrastructure.logging.ExecutionScope;
import com.cead.prospect.infrastructure.logging.LogSanitizer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Loads prospects from a Lusha export file already on disk into a Mailchimp audience — created if
 * needed — plus a fresh empty draft campaign, instead of {@link LushaToMailchimpWorkflowUseCase}'s
 * live Lusha search.
 *
 * <p>Nothing here ever calls Lusha: the file was produced by an earlier, separate
 * {@code POST /api/v1/lusha/prospects/export} run, so this workflow spends no Lusha credits at all.
 * The step order still protects against wasted Mailchimp calls:
 *
 * <ol>
 *   <li><b>Validate and read the file</b> — local only, nothing sent anywhere yet.
 *   <li><b>Deduplicate</b> the prospects found in the file.
 *   <li><b>Find or create the audience</b> by name — a typo in an existing name creates a second,
 *       near-duplicate audience rather than failing loudly, so the name is exactly what goes into
 *       Mailchimp; there is no id to get wrong.
 *   <li><b>Create the empty draft campaign</b> for that audience.
 *   <li><b>Validate each record</b> locally, then upsert it.
 *   <li><b>Write the report</b> — outcomes and prospect data in one file.
 * </ol>
 */
@Service
public class ImportContactsFromFileUseCase {

    private static final Logger log =
            LoggerFactory.getLogger(ImportContactsFromFileUseCase.class);

    private static final Set<String> VALID_STATUSES =
            Set.of("subscribed", "unsubscribed", "cleaned", "pending", "transactional");

    private final ExportPathResolver pathResolver;
    private final ContactsWorkbookReader workbookReader;
    private final Deduplicator deduplicator;
    private final MailchimpClient mailchimpClient;
    private final ImportCandidateValidator candidateValidator;
    private final ImportContactsDocumentFactory documentFactory;
    private final ExportService exportService;
    private final ExecutionLogger executionLogger;

    public ImportContactsFromFileUseCase(
            ExportPathResolver pathResolver,
            ContactsWorkbookReader workbookReader,
            Deduplicator deduplicator,
            MailchimpClient mailchimpClient,
            ImportCandidateValidator candidateValidator,
            ImportContactsDocumentFactory documentFactory,
            ExportService exportService,
            ExecutionLogger executionLogger) {
        this.pathResolver = pathResolver;
        this.workbookReader = workbookReader;
        this.deduplicator = deduplicator;
        this.mailchimpClient = mailchimpClient;
        this.candidateValidator = candidateValidator;
        this.documentFactory = documentFactory;
        this.exportService = exportService;
        this.executionLogger = executionLogger;
    }

    public ImportContactsFromFileResult execute(ImportContactsFromFileCommand command) {
        ExecutionContext context = ExecutionContext.start(Operation.LUSHA_FILE_TO_MAILCHIMP_IMPORT);
        context.attribute("audienceName", command.audienceName());
        context.attribute("campaignName", command.campaignName());
        context.attribute("deduplicationStrategy", command.deduplicateBy().name());

        try (ExecutionScope scope = ExecutionScope.open(context)) {
            try {
                validate(command);

                List<Prospect> prospects = readProspects(context, command.filePath());
                if (prospects.isEmpty()) {
                    throw new ValidationException(
                            "This file contains no prospects to import. Nothing was created in"
                                    + " Mailchimp.",
                            "0 rows parsed from filePath=" + command.filePath());
                }

                context.stats().addReceived(prospects.size());
                executionLogger.stageStarted(context, Stage.DEDUPLICATION, Provider.LOCAL);
                DeduplicationResult<Prospect> dedup =
                        deduplicator.deduplicate(prospects, command.deduplicateBy());
                context.stats().addDuplicatesRemoved(dedup.removed());
                executionLogger.stageSucceeded(
                        context,
                        Stage.DEDUPLICATION,
                        Provider.LOCAL,
                        Map.of("kept", dedup.records().size(), "removed", dedup.removed()));

                AudienceSummaryWithFlag audience = findOrCreateAudience(context, command.audienceName());
                CampaignSummary campaign =
                        createDraftCampaign(context, audience.summary().id(), command.campaignName());

                List<MemberUpsertOutcome> outcomes =
                        importAll(context, command, audience.summary().id(), dedup.records());

                executionLogger.stageStarted(context, Stage.EXCEL_EXPORT, Provider.LOCAL);
                ExportedFile file =
                        exportService.export(
                                documentFactory.build(
                                        context,
                                        command,
                                        command.filePath(),
                                        audience.summary().id(),
                                        audience.summary().name(),
                                        audience.wasCreated(),
                                        campaign.id(),
                                        outcomes,
                                        dedup.records(),
                                        dedup.removed()));
                executionLogger.stageSucceeded(
                        context,
                        Stage.EXCEL_EXPORT,
                        Provider.LOCAL,
                        Map.of("fileName", file.fileName()));

                int created = count(outcomes, MemberUpsertOutcome.ImportStatus.CREATED);
                int updated = count(outcomes, MemberUpsertOutcome.ImportStatus.UPDATED);
                int skipped = count(outcomes, MemberUpsertOutcome.ImportStatus.SKIPPED_INVALID);
                int failed = count(outcomes, MemberUpsertOutcome.ImportStatus.FAILED);

                context.stats().addProcessed(outcomes.size());
                context.stats().addExported(created + updated);
                context.stats().addFailed(failed);

                ExecutionStatus status = deriveStatus(created + updated, failed, skipped);
                executionLogger.executionCompleted(context, status);

                return new ImportContactsFromFileResult(
                        context.executionId(),
                        status,
                        file,
                        audience.summary().id(),
                        audience.summary().name(),
                        audience.wasCreated(),
                        campaign.id(),
                        campaign.title(),
                        prospects.size(),
                        dedup.removed(),
                        outcomes.size(),
                        created,
                        updated,
                        skipped,
                        failed,
                        context.durationMs(),
                        outcomes);

            } catch (ProspectAutomationException e) {
                if (e.errorCode() == ErrorCode.VALIDATION_ERROR
                        || e.errorCode() == ErrorCode.CONFIGURATION_ERROR
                        || e.errorCode() == ErrorCode.AUDIENCE_NOT_FOUND) {
                    executionLogger.executionRejected(context, e.errorCode(), e.getMessage());
                }
                executionLogger.executionCompleted(context, ExecutionStatus.FAILED);
                throw e;
            }
        }
    }

    /** Local checks only. Nothing has been read from disk or sent to Mailchimp yet. */
    private void validate(ImportContactsFromFileCommand command) {
        if (command.filePath() == null || command.filePath().isBlank()) {
            throw new ValidationException("filePath is required.");
        }
        if (command.audienceName() == null || command.audienceName().isBlank()) {
            throw new ValidationException(
                    "audienceName is required: the workflow needs to know which Mailchimp audience to"
                            + " import into (an existing one, or a new one created with this name).");
        }
        if (command.campaignName() == null || command.campaignName().isBlank()) {
            throw new ValidationException(
                    "campaignName is required: an empty draft campaign is always created alongside"
                            + " the audience.");
        }
        if (!VALID_STATUSES.contains(command.statusIfNew().toLowerCase(java.util.Locale.ROOT))) {
            throw new ValidationException(
                    "statusIfNew must be one of %s (got '%s')."
                            .formatted(VALID_STATUSES, command.statusIfNew()));
        }
    }

    private List<Prospect> readProspects(ExecutionContext context, String filePath) {
        executionLogger.stageStarted(context, Stage.FILE_IMPORT, Provider.LOCAL);
        Path resolved = pathResolver.resolveExistingFile(ExportSubdirectory.LUSHA, filePath);
        byte[] content;
        try {
            content = Files.readAllBytes(resolved);
        } catch (IOException e) {
            throw new ValidationException(
                    "This file could not be read.", "IOException reading " + resolved + ": " + e.getMessage());
        }
        List<Prospect> prospects = workbookReader.read(content);
        executionLogger.stageSucceeded(
                context, Stage.FILE_IMPORT, Provider.LOCAL, Map.of("prospectsInFile", prospects.size()));
        return prospects;
    }

    private record AudienceSummaryWithFlag(AudienceSummary summary, boolean wasCreated) {}

    private AudienceSummaryWithFlag findOrCreateAudience(ExecutionContext context, String audienceName) {
        executionLogger.stageStarted(context, Stage.MAILCHIMP_REQUEST, Provider.MAILCHIMP);
        AudienceSummaryWithFlag result =
                mailchimpClient
                        .findAudienceByName(audienceName)
                        .map(existing -> new AudienceSummaryWithFlag(existing, false))
                        .orElseGet(
                                () ->
                                        new AudienceSummaryWithFlag(
                                                mailchimpClient.createAudience(audienceName), true));
        executionLogger.stageSucceeded(
                context,
                Stage.MAILCHIMP_REQUEST,
                Provider.MAILCHIMP,
                Map.of("audienceId", result.summary().id(), "audienceCreated", result.wasCreated()));
        return result;
    }

    private CampaignSummary createDraftCampaign(
            ExecutionContext context, String listId, String campaignName) {
        executionLogger.stageStarted(context, Stage.CAMPAIGN_CREATION, Provider.MAILCHIMP);
        CampaignSummary campaign = mailchimpClient.createDraftCampaign(listId, campaignName);
        executionLogger.stageSucceeded(
                context, Stage.CAMPAIGN_CREATION, Provider.MAILCHIMP, Map.of("campaignId", campaign.id()));
        return campaign;
    }

    private List<MemberUpsertOutcome> importAll(
            ExecutionContext context,
            ImportContactsFromFileCommand command,
            String audienceId,
            List<Prospect> prospects) {

        executionLogger.stageStarted(context, Stage.RECORD_VALIDATION, Provider.LOCAL);
        List<MemberUpsertOutcome> outcomes = new ArrayList<>(prospects.size());
        List<Prospect> importable = new ArrayList<>();

        for (Prospect prospect : prospects) {
            String reason = candidateValidator.rejectionReason(prospect);
            if (reason == null) {
                importable.add(prospect);
            } else {
                outcomes.add(candidateValidator.skipped(prospect, reason));
            }
        }
        executionLogger.stageSucceeded(
                context,
                Stage.RECORD_VALIDATION,
                Provider.LOCAL,
                Map.of("importable", importable.size(), "skipped", outcomes.size()));

        executionLogger.stageStarted(context, Stage.MAILCHIMP_IMPORT, Provider.MAILCHIMP);
        for (Prospect prospect : importable) {
            MemberUpsert member =
                    new MemberUpsert(
                            candidateValidator.normalisedEmail(prospect),
                            prospect.firstName(),
                            prospect.lastName(),
                            prospect.companyName(),
                            prospect.jobTitle(),
                            prospect.phone(),
                            command.statusIfNew(),
                            command.tags());
            try {
                outcomes.add(mailchimpClient.upsertMember(audienceId, member));
            } catch (ProspectAutomationException e) {
                log.error(
                        "import aborted after {} contacts emailMasked={} code={}",
                        outcomes.size(),
                        LogSanitizer.maskEmail(member.email()),
                        e.errorCode());
                executionLogger.stageFailed(
                        context,
                        Stage.MAILCHIMP_IMPORT,
                        Provider.MAILCHIMP,
                        e.errorCode(),
                        null,
                        e.getMessage(),
                        false);
                throw e;
            }
        }
        executionLogger.stageSucceeded(
                context,
                Stage.MAILCHIMP_IMPORT,
                Provider.MAILCHIMP,
                Map.of("contactsAttempted", outcomes.size()));

        return outcomes;
    }

    private int count(List<MemberUpsertOutcome> outcomes, MemberUpsertOutcome.ImportStatus status) {
        return (int) outcomes.stream().filter(o -> o.status() == status).count();
    }

    private ExecutionStatus deriveStatus(int imported, int failed, int skipped) {
        if (imported == 0 && (failed > 0 || skipped > 0)) {
            return ExecutionStatus.FAILED;
        }
        if (failed > 0 || skipped > 0) {
            return ExecutionStatus.PARTIAL_SUCCESS;
        }
        return ExecutionStatus.SUCCESS;
    }
}
