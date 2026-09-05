package com.cead.prospect.application.lusha;

import com.cead.prospect.domain.execution.ExecutionContext;
import com.cead.prospect.domain.export.ExportColumn;
import com.cead.prospect.domain.export.ExportDocument;
import com.cead.prospect.domain.export.ExportSubdirectory;
import com.cead.prospect.domain.model.lusha.Prospect;
import com.cead.prospect.domain.model.lusha.RevealField;
import java.util.List;
import org.springframework.stereotype.Component;

/** Defines the layout of a Lusha prospect spreadsheet. */
@Component
public class LushaExportDocumentFactory {

    private static final List<ExportColumn<Prospect>> COLUMNS =
            List.of(
                    ExportColumn.of("Lusha Contact ID", Prospect::lushaContactId),
                    ExportColumn.of("First Name", Prospect::firstName),
                    ExportColumn.of("Last Name", Prospect::lastName),
                    ExportColumn.of("Full Name", Prospect::fullName),
                    ExportColumn.of("Job Title", Prospect::jobTitle),
                    ExportColumn.of("Seniority", Prospect::seniority),
                    ExportColumn.of("Departments", Prospect::departments),
                    ExportColumn.of("Company", Prospect::companyName),
                    ExportColumn.of("Company Domain", Prospect::companyDomain),
                    ExportColumn.of("Company Industry", Prospect::companyIndustry),
                    ExportColumn.of("Country", Prospect::country),
                    ExportColumn.of("State", Prospect::state),
                    ExportColumn.of("City", Prospect::city),
                    ExportColumn.of("LinkedIn", Prospect::linkedinUrl),
                    ExportColumn.of("Email", Prospect::email),
                    ExportColumn.of("Email Type", Prospect::emailType),
                    ExportColumn.of("Email Confidence", Prospect::emailConfidence),
                    ExportColumn.of("Additional Emails", Prospect::additionalEmails),
                    ExportColumn.of("Phone", Prospect::phone),
                    ExportColumn.of("Phone Type", Prospect::phoneType),
                    ExportColumn.of("Do Not Call", Prospect::doNotCall),
                    ExportColumn.of("Additional Phones", Prospect::additionalPhones),
                    ExportColumn.of("Revealed", Prospect::revealed),
                    ExportColumn.of("Available Data Points", Prospect::availableDataPoints),
                    ExportColumn.of("Estimated Reveal Credits", Prospect::estimatedRevealCredits),
                    ExportColumn.of("Error Code", Prospect::errorCode),
                    ExportColumn.of("Error Message", Prospect::errorMessage));

    public ExportDocument build(
            ExecutionContext context,
            LushaExportCommand command,
            List<Prospect> prospects,
            int duplicatesRemoved,
            int recordsWithoutKey,
            int searchCredits,
            int revealCredits,
            int estimatedRevealCredits) {

        return ExportDocument.builder("lusha_prospects", ExportSubdirectory.LUSHA)
                .sheet("Prospects", COLUMNS, prospects)
                .metadata("executionId", context.executionId())
                .metadata("operation", context.operation())
                .metadata("generatedAt", java.time.OffsetDateTime.now())
                .metadata("source", "Lusha API v3 (contacts/prospecting + contacts/enrich)")
                .metadata("filters", command.criteria().describe())
                .metadata(
                        "revealedFields",
                        command.reveal().isEmpty()
                                ? "NONE (search only, no contact details unlocked)"
                                : command.reveal().stream().map(RevealField::name).toList())
                .metadata("deduplicateBy", command.deduplicateBy())
                .metadata("duplicatesRemoved", duplicatesRemoved)
                .metadata("recordsWithoutDeduplicationKey", recordsWithoutKey)
                .metadata("prospectsExported", prospects.size())
                // Credit accounting belongs in the file: it is the only durable record of spend.
                .metadata("estimatedRevealCredits", estimatedRevealCredits)
                .metadata("searchCreditsCharged", searchCredits)
                .metadata("revealCreditsCharged", revealCredits)
                .metadata("totalCreditsCharged", searchCredits + revealCredits)
                .build();
    }
}
