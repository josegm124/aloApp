package com.cead.prospect.application.lusha;

import com.cead.prospect.application.port.ExportService;
import com.cead.prospect.domain.execution.ExecutionContext;
import com.cead.prospect.domain.execution.ExecutionStatus;
import com.cead.prospect.domain.execution.Operation;
import com.cead.prospect.domain.execution.Provider;
import com.cead.prospect.domain.execution.Stage;
import com.cead.prospect.domain.export.ExportedFile;
import com.cead.prospect.exception.ProspectAutomationException;
import com.cead.prospect.infrastructure.logging.ExecutionLogger;
import com.cead.prospect.infrastructure.logging.ExecutionScope;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Searches Lusha for prospects and writes them to a spreadsheet.
 *
 * <p>Acquisition — validation, search, deduplication, the credit budget check and enrichment — is
 * delegated to {@link LushaProspectFetcher}, which the Lusha-to-Mailchimp workflow also uses. What
 * remains here is this operation's own responsibility: turning the result into a file and a
 * response.
 *
 * <p>There is no scheduled counterpart to this class, by design: Lusha operations spend credits and
 * must always be someone's explicit decision.
 */
@Service
public class ExportLushaProspectsUseCase {

    private final LushaProspectFetcher fetcher;
    private final ExportService exportService;
    private final LushaExportDocumentFactory documentFactory;
    private final ExecutionLogger executionLogger;

    public ExportLushaProspectsUseCase(
            LushaProspectFetcher fetcher,
            ExportService exportService,
            LushaExportDocumentFactory documentFactory,
            ExecutionLogger executionLogger) {
        this.fetcher = fetcher;
        this.exportService = exportService;
        this.documentFactory = documentFactory;
        this.executionLogger = executionLogger;
    }

    public LushaExportResult execute(LushaExportCommand command) {
        ExecutionContext context = ExecutionContext.start(Operation.LUSHA_PROSPECT_EXPORT);
        context.attribute("deduplicationStrategy", command.deduplicateBy().name());
        context.attribute(
                "revealFields",
                command.reveal().isEmpty()
                        ? "NONE"
                        : String.join(
                                "|", command.reveal().stream().map(Enum::name).toList()));

        // Catch inside the scope: the final line of a failed run must still carry executionId.
        try (ExecutionScope scope = ExecutionScope.open(context)) {
            try {
                LushaProspectFetcher.FetchOutcome outcome =
                        fetcher.fetch(
                                context,
                                command.criteria(),
                                command.reveal(),
                                command.deduplicateBy(),
                                command.maxResults(),
                                command.maxRevealCredits());

                context.stats().addRequested(outcome.prospectsFound());
                context.stats().addReceived(outcome.prospectsFound());
                context.stats().addDuplicatesRemoved(outcome.duplicatesRemoved());
                context.stats().addProcessed(outcome.prospects().size());
                context.stats().addFailed(outcome.enrichmentFailures());

                executionLogger.stageStarted(context, Stage.EXCEL_EXPORT, Provider.LOCAL);
                ExportedFile file =
                        exportService.export(
                                documentFactory.build(
                                        context,
                                        command,
                                        outcome.prospects(),
                                        outcome.duplicatesRemoved(),
                                        outcome.recordsWithoutDeduplicationKey(),
                                        outcome.searchCreditsCharged(),
                                        outcome.revealCreditsCharged(),
                                        outcome.estimatedRevealCredits()));
                context.stats().addExported(outcome.prospects().size());
                executionLogger.stageSucceeded(
                        context,
                        Stage.EXCEL_EXPORT,
                        Provider.LOCAL,
                        Map.of(
                                "fileName", file.fileName(),
                                "totalCreditsCharged", outcome.totalCreditsCharged()));

                ExecutionStatus status = context.stats().deriveStatus();
                executionLogger.executionCompleted(context, status);

                return new LushaExportResult(
                        context.executionId(),
                        status,
                        file,
                        outcome.prospectsFound(),
                        outcome.prospects().size(),
                        outcome.duplicatesRemoved(),
                        outcome.prospectsEnriched(),
                        outcome.searchCreditsCharged(),
                        outcome.revealCreditsCharged(),
                        outcome.estimatedRevealCredits(),
                        context.durationMs(),
                        outcome.prospects());

            } catch (ProspectAutomationException e) {
                // "Rejected" is reserved for failures that stopped the run before it did any
                // billable work; anything else is simply a failure.
                if (e.errorCode() == com.cead.prospect.exception.ErrorCode.VALIDATION_ERROR
                        || e.errorCode()
                                == com.cead.prospect.exception.ErrorCode.LUSHA_CREDIT_RISK) {
                    executionLogger.executionRejected(context, e.errorCode(), e.getMessage());
                }
                executionLogger.executionCompleted(context, ExecutionStatus.FAILED);
                throw e;
            }
        }
    }
}
