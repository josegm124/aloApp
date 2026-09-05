package com.cead.prospect.application.workflow;

import com.cead.prospect.domain.execution.ExecutionContext;
import com.cead.prospect.domain.export.ExportColumn;
import com.cead.prospect.domain.export.ExportDocument;
import com.cead.prospect.domain.export.ExportSubdirectory;
import com.cead.prospect.domain.model.lusha.Prospect;
import com.cead.prospect.domain.model.mailchimp.MemberUpsertOutcome;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Lays out the file-upload workflow's report, mirroring {@link ImportExportDocumentFactory} but for
 * a run that read prospects from a file instead of searching Lusha directly — so there are no
 * credit figures to record, and the audience/campaign that received the contacts are recorded
 * instead.
 */
@Component
public class ImportContactsDocumentFactory {

    private static final List<ExportColumn<MemberUpsertOutcome>> OUTCOME_COLUMNS =
            List.of(
                    ExportColumn.of("Email", MemberUpsertOutcome::email),
                    ExportColumn.of("Result", outcome -> outcome.status().name()),
                    ExportColumn.of("Imported", MemberUpsertOutcome::succeeded),
                    ExportColumn.of("Detail", MemberUpsertOutcome::detail));

    private static final List<ExportColumn<Prospect>> PROSPECT_COLUMNS =
            List.of(
                    ExportColumn.of("First Name", Prospect::firstName),
                    ExportColumn.of("Last Name", Prospect::lastName),
                    ExportColumn.of("Job Title", Prospect::jobTitle),
                    ExportColumn.of("Company", Prospect::companyName),
                    ExportColumn.of("Company Domain", Prospect::companyDomain),
                    ExportColumn.of("Country", Prospect::country),
                    ExportColumn.of("City", Prospect::city),
                    ExportColumn.of("Email", Prospect::email),
                    ExportColumn.of("Phone", Prospect::phone),
                    ExportColumn.of("LinkedIn", Prospect::linkedinUrl));

    public ExportDocument build(
            ExecutionContext context,
            ImportContactsFromFileCommand command,
            String sourceFilePath,
            String audienceId,
            String audienceName,
            boolean audienceCreated,
            String campaignId,
            List<MemberUpsertOutcome> outcomes,
            List<Prospect> prospects,
            int duplicatesRemoved) {

        return ExportDocument.builder("contacts_from_file_import", ExportSubdirectory.IMPORTS)
                .sheet("Import Results", OUTCOME_COLUMNS, outcomes)
                .sheet("Prospects", PROSPECT_COLUMNS, prospects)
                .metadata("executionId", context.executionId())
                .metadata("operation", context.operation())
                .metadata("generatedAt", java.time.OffsetDateTime.now())
                .metadata("sourceFile", sourceFilePath)
                .metadata("audienceId", audienceId)
                .metadata("audienceName", audienceName)
                .metadata("audienceCreated", audienceCreated)
                .metadata("campaignId", campaignId)
                .metadata("campaignName", command.campaignName())
                .metadata("statusIfNew", command.statusIfNew())
                .metadata("tags", command.tags().isEmpty() ? "none" : command.tags())
                .metadata("deduplicateBy", command.deduplicateBy())
                .metadata("prospectsInFile", prospects.size() + duplicatesRemoved)
                .metadata("duplicatesRemoved", duplicatesRemoved)
                .metadata("contactsAttempted", outcomes.size())
                .metadata(
                        "contactsImported",
                        outcomes.stream().filter(MemberUpsertOutcome::succeeded).count())
                .build();
    }
}
