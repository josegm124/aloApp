package com.cead.prospect.application.mailchimp;

import com.cead.prospect.application.port.ExportService;
import com.cead.prospect.application.port.MailchimpClient;
import com.cead.prospect.config.MailchimpProperties;
import com.cead.prospect.domain.dedup.DeduplicationResult;
import com.cead.prospect.domain.dedup.Deduplicator;
import com.cead.prospect.domain.execution.ExecutionContext;
import com.cead.prospect.domain.execution.ExecutionStatus;
import com.cead.prospect.domain.execution.Provider;
import com.cead.prospect.domain.execution.Stage;
import com.cead.prospect.domain.export.ExportDocument;
import com.cead.prospect.domain.export.ExportedFile;
import com.cead.prospect.domain.model.mailchimp.CampaignQuery;
import com.cead.prospect.domain.model.mailchimp.CampaignStatistics;
import com.cead.prospect.domain.model.mailchimp.CampaignSummary;
import com.cead.prospect.domain.model.mailchimp.MailchimpMemberProfile;
import com.cead.prospect.domain.model.mailchimp.RecipientActivity;
import com.cead.prospect.exception.ErrorCode;
import com.cead.prospect.exception.ProspectAutomationException;
import com.cead.prospect.exception.ValidationException;
import com.cead.prospect.infrastructure.logging.ExecutionLogger;
import com.cead.prospect.infrastructure.logging.ExecutionScope;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;

/**
 * Exports Mailchimp campaign statistics to a spreadsheet — one file per campaign.
 *
 * <p>The single entry point for every Mailchimp export: both HTTP endpoints and the scheduled job
 * all call {@link #execute(MailchimpExportCommand)}. Duplicating this orchestration for the
 * scheduler would guarantee the two drift apart, which is precisely the bug this design prevents. A
 * single-campaign request is simply a run whose campaign list has one element.
 *
 * <p>Partial failure is a first-class outcome. When one campaign's report cannot be fetched during
 * an all-campaign export, that campaign is counted as failed and the run continues: an operator
 * would rather have 47 of 48 files than nothing at all. The result says {@code PARTIAL_SUCCESS} so
 * the caller knows the difference.
 *
 * <p>Deduplication runs <em>per campaign</em>, never across campaigns: each campaign's recipient
 * list is deduplicated and exported before the next campaign's file is even started.
 *
 * <h2>Concurrency</h2>
 *
 * <p>Campaigns are processed on a bounded worker pool, sized by
 * {@code app.mailchimp.max-concurrent-campaign-exports} (default 8 — 20% below Mailchimp's
 * documented 10-simultaneous-connections-per-API-key ceiling, so this run never trips a 429 on its
 * own and still leaves headroom for anything else touching the account at the same time).
 *
 * <p>Only the network-and-file work for one campaign runs on a worker thread. Every piece of shared
 * mutable state — {@code context.stats()}, the accumulated {@code files} list, the running
 * totals — is written from the calling thread only, after draining each {@link Future}, so none of
 * it needs to be made thread-safe. The one exception is the per-audience member-profile cache,
 * which is a {@link ConcurrentHashMap} for exactly this reason: several campaigns sharing an
 * audience can race to populate it, and {@code computeIfAbsent} guarantees only one of them
 * actually fetches it.
 *
 * <p>The executionId/operation MDC context is captured once and re-applied on every worker thread,
 * so a log line written by a framework component during a worker's HTTP call still carries it —
 * {@link ExecutionLogger}'s own structured lines don't need this (they read {@code context}
 * directly), but Spring's and the HTTP client's own log lines do.
 *
 * <p>A fatal, whole-account error (auth failure, secret missing, rate limit) discovered by one
 * worker stops <em>new</em> work from starting, but campaigns already in flight on other workers are
 * allowed to finish rather than being forcibly cancelled — so up to {@code
 * maxConcurrentCampaignExports - 1} extra campaigns may still complete (and their files still land
 * on disk) before the run reports failure. That is an accepted, documented trade-off of running in
 * parallel at all; the alternative (hard cancellation mid-request) risks leaving a half-written file
 * behind, which is worse.
 */
@Service
public class ExportMailchimpCampaignsUseCase {

    private final MailchimpClient mailchimpClient;
    private final ExportService exportService;
    private final Deduplicator deduplicator;
    private final MailchimpExportDocumentFactory documentFactory;
    private final MailchimpProperties properties;
    private final ExecutionLogger executionLogger;

    public ExportMailchimpCampaignsUseCase(
            MailchimpClient mailchimpClient,
            ExportService exportService,
            Deduplicator deduplicator,
            MailchimpExportDocumentFactory documentFactory,
            MailchimpProperties properties,
            ExecutionLogger executionLogger) {
        this.mailchimpClient = mailchimpClient;
        this.exportService = exportService;
        this.deduplicator = deduplicator;
        this.documentFactory = documentFactory;
        this.properties = properties;
        this.executionLogger = executionLogger;
    }

    public MailchimpExportResult execute(MailchimpExportCommand command) {
        ExecutionContext context = ExecutionContext.start(command.operation());
        context.attribute("deduplicationStrategy", command.deduplicateBy().name());
        if (command.isSingleCampaign()) {
            context.attribute("campaignId", command.campaignId());
        }

        // The catch lives INSIDE the scope so the final log line of a failed run still carries
        // executionId in the MDC; a try/catch wrapped around the scope would have unwound it first.
        try (ExecutionScope scope = ExecutionScope.open(context)) {
            try {
                executionLogger.stageStarted(context, Stage.VALIDATION, Provider.LOCAL);
                validate(command);

                boolean includeActivity =
                        command.includeRecipientActivity() != null
                                ? command.includeRecipientActivity()
                                : properties.includeRecipientActivity();

                executionLogger.stageStarted(context, Stage.MAILCHIMP_REQUEST, Provider.MAILCHIMP);
                List<String> campaignIds = resolveCampaignIds(context, command);
                context.stats().addRequested(campaignIds.size());

                List<CampaignTaskResult> results =
                        processCampaignsConcurrently(context, command, campaignIds, includeActivity);

                // Aggregation happens here, sequentially, on the calling thread only — see class
                // javadoc for why nothing above this line needs to be thread-safe.
                List<MailchimpExportResult.CampaignFileOutcome> files = new ArrayList<>();
                int totalRecipientRows = 0;
                int totalDuplicatesRemoved = 0;
                ProspectAutomationException fatal = null;

                for (CampaignTaskResult result : results) {
                    switch (result.type()) {
                        case SUCCESS -> {
                            files.add(result.file());
                            context.stats().addReceived(1);
                            context.stats().addProcessed(1);
                            context.stats().addExported(1);
                            context.stats().addDuplicatesRemoved(result.duplicatesRemoved());
                            totalRecipientRows += result.deduplicatedRecords();
                            totalDuplicatesRemoved += result.duplicatesRemoved();
                        }
                        case SKIPPED_NON_FATAL -> {
                            context.stats().addReceived(1);
                            context.stats().addFailed(1);
                        }
                        case FATAL -> {
                            if (fatal == null) {
                                fatal = result.fatalException();
                            }
                        }
                        case ABORTED_EARLY -> {
                            // Never attempted once a fatal error was already known; contributes
                            // nothing to the counters, exactly as if it had never been requested.
                        }
                    }
                }

                executionLogger.stageSucceeded(context, Stage.MAILCHIMP_REQUEST, Provider.MAILCHIMP);

                if (fatal != null) {
                    throw fatal;
                }

                ExecutionStatus status = context.stats().deriveStatus();
                executionLogger.executionCompleted(context, status);

                return new MailchimpExportResult(
                        context.executionId(),
                        status,
                        campaignIds.size(),
                        files.size(),
                        context.stats().recordsFailed(),
                        totalRecipientRows,
                        totalDuplicatesRemoved,
                        context.durationMs(),
                        files);

            } catch (ProspectAutomationException e) {
                executionLogger.executionCompleted(context, ExecutionStatus.FAILED);
                throw e;
            }
        }
    }

    /**
     * Runs {@link #processCampaign} for every campaign on a bounded worker pool, capped at
     * {@code min(configured concurrency, campaign count)} so a small run never allocates threads it
     * cannot use.
     */
    private List<CampaignTaskResult> processCampaignsConcurrently(
            ExecutionContext context,
            MailchimpExportCommand command,
            List<String> campaignIds,
            boolean includeActivity) {

        if (campaignIds.isEmpty()) {
            return List.of();
        }

        int concurrency = Math.min(properties.maxConcurrentCampaignExports(), campaignIds.size());
        Map<String, Map<String, MailchimpMemberProfile>> memberProfilesByList =
                new ConcurrentHashMap<>();
        AtomicBoolean abortRequested = new AtomicBoolean(false);
        AtomicReference<ProspectAutomationException> fatalException = new AtomicReference<>();

        // Daemon threads, named for easy identification in a thread dump; never must outlive the
        // request that started them.
        ExecutorService executor =
                Executors.newFixedThreadPool(
                        concurrency,
                        runnable -> {
                            Thread t = new Thread(runnable, "mailchimp-export-worker");
                            t.setDaemon(true);
                            return t;
                        });

        // Captured once so every worker thread's framework-level log lines (Spring, the HTTP
        // client) still carry executionId/operation, exactly as ExecutionScope arranges for the
        // calling thread.
        Map<String, String> mdcContext = MDC.getCopyOfContextMap();

        try {
            List<Future<CampaignTaskResult>> futures =
                    campaignIds.stream()
                            .map(
                                    campaignId ->
                                            executor.submit(
                                                    () ->
                                                            runWithMdc(
                                                                    mdcContext,
                                                                    () ->
                                                                            processCampaign(
                                                                                    context,
                                                                                    command,
                                                                                    campaignId,
                                                                                    includeActivity,
                                                                                    memberProfilesByList,
                                                                                    abortRequested,
                                                                                    fatalException))))
                            .toList();

            return futures.stream().map(this::drain).collect(Collectors.toList());

        } finally {
            executor.shutdown();
            awaitTermination(executor);
        }
    }

    private CampaignTaskResult drain(Future<CampaignTaskResult> future) {
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProspectAutomationException(
                    ErrorCode.INTERNAL_ERROR,
                    "The export was interrupted.",
                    "InterruptedException waiting for a campaign export task",
                    e);
        } catch (ExecutionException e) {
            // processCampaign() is expected to catch every ProspectAutomationException itself and
            // report it as a CampaignTaskResult; reaching here with one anyway means some call
            // inside it was not wrapped (a gap to close, not something to paper over) — so its real
            // error code is preserved rather than relabelled INTERNAL_ERROR, which would hide
            // exactly the information needed to diagnose it. Anything that is not even a
            // ProspectAutomationException is a genuine unexpected local bug.
            if (e.getCause() instanceof ProspectAutomationException cause) {
                throw cause;
            }
            throw new ProspectAutomationException(
                    ErrorCode.INTERNAL_ERROR,
                    "An unexpected error occurred while exporting a campaign.",
                    String.valueOf(e.getCause()),
                    e);
        }
    }

    private CampaignTaskResult runWithMdc(
            Map<String, String> mdcContext, java.util.function.Supplier<CampaignTaskResult> task) {
        Map<String, String> previous = MDC.getCopyOfContextMap();
        try {
            if (mdcContext != null) {
                MDC.setContextMap(mdcContext);
            }
            return task.get();
        } finally {
            if (previous != null) {
                MDC.setContextMap(previous);
            } else {
                MDC.clear();
            }
        }
    }

    private void awaitTermination(ExecutorService executor) {
        try {
            if (!executor.awaitTermination(5, TimeUnit.MINUTES)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        }
    }

    /**
     * Decides whether a campaign-level failure (fetching the report, or fetching its recipient
     * activity) aborts the whole run or just this one campaign, and logs accordingly.
     *
     * <p>Shared by both call sites in {@link #processCampaign} so the fatal/non-fatal decision is
     * made exactly once, in exactly one place — a failure discovered later in a campaign's pipeline
     * must be treated identically to one discovered earlier, not accidentally escape uncaught.
     */
    private CampaignTaskResult handleCampaignFailure(
            ExecutionContext context,
            MailchimpExportCommand command,
            String campaignId,
            ProspectAutomationException e,
            AtomicBoolean abortRequested,
            AtomicReference<ProspectAutomationException> fatalException) {

        // A single campaign's failure must not discard files other workers already wrote, unless
        // it is a whole-account problem, which would repeat for every campaign anyway.
        if (isFatalForWholeRun(e) || command.isSingleCampaign()) {
            abortRequested.set(true);
            fatalException.compareAndSet(null, e);
            executionLogger.stageFailed(
                    context, Stage.MAILCHIMP_REQUEST, Provider.MAILCHIMP, e.errorCode(), null, e.getMessage(), false);
            return CampaignTaskResult.fatal(e);
        }
        executionLogger.stageFailed(
                context,
                Stage.MAILCHIMP_REQUEST,
                Provider.MAILCHIMP,
                e.errorCode(),
                null,
                "campaignId=%s %s".formatted(campaignId, e.getMessage()),
                true);
        return CampaignTaskResult.skippedNonFatal();
    }

    /**
     * Does the network-and-file work for exactly one campaign. Runs on a worker thread; touches no
     * shared mutable state except {@code memberProfilesByList} (a {@link ConcurrentHashMap}) and
     * the two atomics, all of which are safe for concurrent use by design.
     *
     * <p>Never throws for an expected failure — every outcome, including a fatal one, comes back as
     * a {@link CampaignTaskResult} so the caller can aggregate every task's result uniformly after
     * all of them have finished.
     */
    private CampaignTaskResult processCampaign(
            ExecutionContext context,
            MailchimpExportCommand command,
            String campaignId,
            boolean includeActivity,
            Map<String, Map<String, MailchimpMemberProfile>> memberProfilesByList,
            AtomicBoolean abortRequested,
            AtomicReference<ProspectAutomationException> fatalException) {

        if (abortRequested.get()) {
            return CampaignTaskResult.abortedEarly();
        }

        CampaignStatistics report;
        try {
            report = mailchimpClient.fetchReport(campaignId);
        } catch (ProspectAutomationException e) {
            return handleCampaignFailure(context, command, campaignId, e, abortRequested, fatalException);
        }

        List<RecipientActivity> recipients;
        try {
            recipients =
                    includeActivity
                            ? mailchimpClient.fetchRecipientActivity(campaignId, report.campaignTitle())
                            : null;
        } catch (ProspectAutomationException e) {
            // The report call above already succeeded, so this campaign is real and countable —
            // still routed through the same fatal/non-fatal decision as a failed report fetch,
            // rather than letting the exception escape the task and get misreported as an
            // unexpected local bug.
            return handleCampaignFailure(context, command, campaignId, e, abortRequested, fatalException);
        }

        // One fetch per AUDIENCE for the whole run, not per campaign: many campaigns share an
        // audience, and computeIfAbsent on this ConcurrentHashMap guarantees exactly one of the
        // (possibly several concurrent) campaigns targeting it actually downloads it.
        Map<String, MailchimpMemberProfile> memberProfiles =
                includeActivity && report.listId() != null && !report.listId().isBlank()
                        ? memberProfilesByList.computeIfAbsent(report.listId(), this::fetchMemberProfiles)
                        : Map.of();

        DeduplicationResult<RecipientActivity> deduplicated =
                dedupeRecipients(context, command, recipients);

        executionLogger.stageStarted(context, Stage.EXCEL_EXPORT, Provider.LOCAL);
        ExportDocument document =
                documentFactory.build(
                        context,
                        command,
                        report,
                        deduplicated == null ? null : deduplicated.records(),
                        deduplicated == null ? 0 : deduplicated.removed(),
                        deduplicated == null ? 0 : deduplicated.recordsWithoutKey(),
                        memberProfiles);

        ExportedFile file = exportService.export(document);
        executionLogger.stageSucceeded(
                context,
                Stage.EXCEL_EXPORT,
                Provider.LOCAL,
                Map.of(
                        "campaignId", campaignId,
                        "fileName", file.fileName(),
                        "fileSizeBytes", file.sizeBytes()));

        return CampaignTaskResult.success(
                new MailchimpExportResult.CampaignFileOutcome(
                        campaignId, report.campaignTitle(), file, file.records()),
                deduplicated == null ? 0 : deduplicated.records().size(),
                deduplicated == null ? 0 : deduplicated.removed());
    }

    /** Outcome of processing one campaign, returned instead of thrown so results can be drained uniformly. */
    private enum CampaignOutcomeType {
        SUCCESS,
        SKIPPED_NON_FATAL,
        FATAL,
        ABORTED_EARLY
    }

    private record CampaignTaskResult(
            CampaignOutcomeType type,
            MailchimpExportResult.CampaignFileOutcome file,
            int deduplicatedRecords,
            int duplicatesRemoved,
            ProspectAutomationException fatalException) {

        static CampaignTaskResult success(
                MailchimpExportResult.CampaignFileOutcome file, int deduplicatedRecords, int duplicatesRemoved) {
            return new CampaignTaskResult(
                    CampaignOutcomeType.SUCCESS, file, deduplicatedRecords, duplicatesRemoved, null);
        }

        static CampaignTaskResult skippedNonFatal() {
            return new CampaignTaskResult(CampaignOutcomeType.SKIPPED_NON_FATAL, null, 0, 0, null);
        }

        static CampaignTaskResult fatal(ProspectAutomationException e) {
            return new CampaignTaskResult(CampaignOutcomeType.FATAL, null, 0, 0, e);
        }

        static CampaignTaskResult abortedEarly() {
            return new CampaignTaskResult(CampaignOutcomeType.ABORTED_EARLY, null, 0, 0, null);
        }
    }

    /**
     * Resolves which campaigns to report on.
     *
     * <p>For an all-campaign run only sent campaigns are considered: Mailchimp produces no report
     * for a draft, so including them would guarantee one 404 per draft.
     */
    private List<String> resolveCampaignIds(
            ExecutionContext context, MailchimpExportCommand command) {

        if (command.isSingleCampaign()) {
            return List.of(command.campaignId());
        }

        CampaignQuery query =
                new CampaignQuery(
                        command.status() == null || command.status().isBlank()
                                ? "sent"
                                : command.status(),
                        command.sinceSendTime(),
                        command.beforeSendTime(),
                        command.maxCampaigns());

        List<CampaignSummary> campaigns = mailchimpClient.listCampaigns(query);
        return campaigns.stream().filter(CampaignSummary::hasReport).map(CampaignSummary::id).toList();
    }

    /**
     * Fetches the audience once and indexes it by lower-cased email, so the document factory can
     * fill in Nombre/Teléfono/Cargo/Industria with an O(1) lookup per recipient rather than a call
     * per recipient. A failure here must not sink the campaign export — those cells simply stay
     * blank, exactly as if this call had never been attempted.
     */
    private Map<String, MailchimpMemberProfile> fetchMemberProfiles(String listId) {
        try {
            return mailchimpClient.listMembers(listId).stream()
                    .filter(m -> m.email() != null)
                    .collect(
                            Collectors.toMap(
                                    m -> m.email().toLowerCase(Locale.ROOT), m -> m, (first, second) -> first));
        } catch (ProspectAutomationException e) {
            return Map.of();
        }
    }

    /** Deduplicates one campaign's recipient rows. Never mixes rows from a different campaign. */
    private DeduplicationResult<RecipientActivity> dedupeRecipients(
            ExecutionContext context,
            MailchimpExportCommand command,
            List<RecipientActivity> recipients) {

        if (recipients == null) {
            return null;
        }
        executionLogger.stageStarted(context, Stage.DEDUPLICATION, Provider.LOCAL);
        DeduplicationResult<RecipientActivity> result =
                deduplicator.deduplicate(recipients, command.deduplicateBy());
        executionLogger.stageSucceeded(
                context,
                Stage.DEDUPLICATION,
                Provider.LOCAL,
                Map.of(
                        "deduplicationStrategy", command.deduplicateBy(),
                        "recordsWithoutKey", result.recordsWithoutKey()));
        return result;
    }

    private void validate(MailchimpExportCommand command) {
        if (command.sinceSendTime() != null
                && command.beforeSendTime() != null
                && command.sinceSendTime().isAfter(command.beforeSendTime())) {
            throw new ValidationException(
                    "sinceSendTime must be earlier than beforeSendTime.",
                    "since=%s before=%s"
                            .formatted(command.sinceSendTime(), command.beforeSendTime()));
        }
        if (command.maxCampaigns() != null && command.maxCampaigns() < 1) {
            throw new ValidationException("maxCampaigns must be at least 1 when supplied.");
        }
    }

    /** Account-level problems repeat for every campaign, so continuing would only waste calls. */
    private boolean isFatalForWholeRun(ProspectAutomationException e) {
        ErrorCode code = e.errorCode();
        return code == ErrorCode.AUTHENTICATION_ERROR
                || code == ErrorCode.SECRET_NOT_FOUND
                || code == ErrorCode.RATE_LIMIT_ERROR
                || code == ErrorCode.LUSHA_CREDIT_RISK;
    }
}
