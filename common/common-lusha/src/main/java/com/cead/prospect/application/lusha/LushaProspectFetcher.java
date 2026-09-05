package com.cead.prospect.application.lusha;

import com.cead.prospect.application.port.LushaClient;
import com.cead.prospect.config.LushaProperties;
import com.cead.prospect.domain.dedup.DeduplicationField;
import com.cead.prospect.domain.dedup.DeduplicationResult;
import com.cead.prospect.domain.dedup.Deduplicator;
import com.cead.prospect.domain.execution.ExecutionContext;
import com.cead.prospect.domain.execution.Provider;
import com.cead.prospect.domain.execution.Stage;
import com.cead.prospect.domain.model.lusha.Prospect;
import com.cead.prospect.domain.model.lusha.ProspectEnrichmentResult;
import com.cead.prospect.domain.model.lusha.ProspectSearchCriteria;
import com.cead.prospect.domain.model.lusha.ProspectSearchResult;
import com.cead.prospect.domain.model.lusha.RevealField;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Acquires prospects from Lusha: validate, search, deduplicate, budget-check, enrich.
 *
 * <p>Extracted so the plain Lusha export and the Lusha-to-Mailchimp workflow share one
 * implementation. Duplicating this sequence would mean maintaining two versions of the credit
 * guard, and the day they drifted apart the cheaper-looking one would quietly cost money.
 *
 * <p>The order of the steps is the credit-control design:
 *
 * <ol>
 *   <li>Validate locally — a bad request costs nothing.
 *   <li>Search with hard bounds on pages and results.
 *   <li><b>Deduplicate before enriching</b>, so the reveal is paid for on the surviving set only.
 *   <li>Compare Lusha's own per-contact price against the caller's budget, and stop if it is over.
 *   <li>Enrich in batches, and only contacts that hold at least one requested field.
 * </ol>
 */
@Component
public class LushaProspectFetcher {

    private final LushaClient lushaClient;
    private final Deduplicator deduplicator;
    private final LushaRequestValidator validator;
    private final LushaProperties properties;
    private final com.cead.prospect.infrastructure.logging.ExecutionLogger executionLogger;

    public LushaProspectFetcher(
            LushaClient lushaClient,
            Deduplicator deduplicator,
            LushaRequestValidator validator,
            LushaProperties properties,
            com.cead.prospect.infrastructure.logging.ExecutionLogger executionLogger) {
        this.lushaClient = lushaClient;
        this.deduplicator = deduplicator;
        this.validator = validator;
        this.properties = properties;
        this.executionLogger = executionLogger;
    }

    /**
     * Runs the full acquisition sequence.
     *
     * @param reveal empty means "search only": no contact details, no reveal charges
     */
    public FetchOutcome fetch(
            ExecutionContext context,
            ProspectSearchCriteria criteria,
            List<RevealField> reveal,
            DeduplicationField deduplicateBy,
            Integer maxResults,
            Integer maxRevealCredits) {

        executionLogger.stageStarted(context, Stage.VALIDATION, Provider.LOCAL);
        validator.validateCriteria(criteria);
        int effectiveMax = validator.resolveMaxResults(maxResults);
        executionLogger.stageSucceeded(context, Stage.VALIDATION, Provider.LOCAL);

        SearchOutcome search = searchAll(context, criteria, effectiveMax);

        executionLogger.stageStarted(context, Stage.DEDUPLICATION, Provider.LOCAL);
        DeduplicationResult<Prospect> deduplicated =
                deduplicator.deduplicate(search.prospects(), deduplicateBy);
        executionLogger.stageSucceeded(
                context,
                Stage.DEDUPLICATION,
                Provider.LOCAL,
                Map.of(
                        "deduplicationStrategy", deduplicateBy,
                        "removed", deduplicated.removed(),
                        "recordsWithoutKey", deduplicated.recordsWithoutKey()));

        List<Prospect> prospects = deduplicated.records();
        int estimatedCredits = 0;
        int revealCredits = 0;
        int enrichedCount = 0;
        int failedCount = 0;

        if (reveal != null && !reveal.isEmpty() && !prospects.isEmpty()) {
            // Estimated on the deduplicated set, because that is what would actually be charged.
            estimatedCredits = prospects.stream().mapToInt(Prospect::estimatedRevealCredits).sum();
            validator.validateCreditBudget(estimatedCredits, maxRevealCredits);

            EnrichmentOutcome enrichment = enrich(context, prospects, reveal);
            prospects = enrichment.prospects();
            revealCredits = enrichment.creditsCharged();
            enrichedCount = enrichment.enrichedCount();
            failedCount = enrichment.failedCount();
        }

        return new FetchOutcome(
                prospects,
                search.prospects().size(),
                deduplicated.removed(),
                deduplicated.recordsWithoutKey(),
                enrichedCount,
                failedCount,
                search.creditsCharged(),
                revealCredits,
                estimatedCredits);
    }

    private SearchOutcome searchAll(
            ExecutionContext context, ProspectSearchCriteria criteria, int maxResults) {

        executionLogger.stageStarted(context, Stage.LUSHA_SEARCH_REQUEST, Provider.LUSHA);

        List<Prospect> collected = new ArrayList<>();
        int pageSize = Math.min(properties.pageSize(), Math.max(10, maxResults));
        int creditsCharged = 0;

        for (int page = 0; page < properties.maxPages(); page++) {
            ProspectSearchResult result = lushaClient.search(criteria, page, pageSize);
            creditsCharged += result.creditsCharged();
            collected.addAll(result.prospects());

            if (collected.size() >= maxResults) {
                collected = new ArrayList<>(collected.subList(0, maxResults));
                break;
            }
            if (result.isLastPage()) {
                break;
            }
        }

        executionLogger.stageSucceeded(
                context,
                Stage.LUSHA_SEARCH_REQUEST,
                Provider.LUSHA,
                Map.of("prospectsFound", collected.size(), "searchCreditsCharged", creditsCharged));

        return new SearchOutcome(collected, creditsCharged);
    }

    private EnrichmentOutcome enrich(
            ExecutionContext context, List<Prospect> prospects, List<RevealField> reveal) {

        executionLogger.stageStarted(context, Stage.LUSHA_ENRICH_REQUEST, Provider.LUSHA);

        // Sending a contact that holds none of the requested fields cannot return data, so it only
        // adds exposure to a failed batch.
        List<Prospect> eligible =
                prospects.stream()
                        .filter(
                                p ->
                                        p.availableDataPoints().isEmpty()
                                                || reveal.stream()
                                                        .anyMatch(
                                                                field ->
                                                                        p.availableDataPoints()
                                                                                .contains(
                                                                                        field
                                                                                                .wireValue())))
                        .toList();

        Map<String, Prospect> byId = new LinkedHashMap<>();
        prospects.forEach(p -> byId.put(p.lushaContactId(), p));

        int batchSize = properties.enrichBatchSize();
        int creditsCharged = 0;
        int enrichedCount = 0;
        int failedCount = 0;

        for (int start = 0; start < eligible.size(); start += batchSize) {
            List<String> ids =
                    eligible.subList(start, Math.min(start + batchSize, eligible.size())).stream()
                            .map(Prospect::lushaContactId)
                            .toList();

            ProspectEnrichmentResult batch = lushaClient.enrich(ids, reveal);
            creditsCharged += batch.creditsCharged();

            for (Prospect enriched : batch.prospects()) {
                Prospect preview = byId.get(enriched.lushaContactId());
                if (preview == null) {
                    continue;
                }
                byId.put(enriched.lushaContactId(), preview.mergedWith(enriched));
                if (enriched.hasError()) {
                    failedCount++;
                } else {
                    enrichedCount++;
                }
            }
        }

        executionLogger.stageSucceeded(
                context,
                Stage.LUSHA_ENRICH_REQUEST,
                Provider.LUSHA,
                Map.of(
                        "contactsSubmitted", eligible.size(),
                        "contactsEnriched", enrichedCount,
                        "revealCreditsCharged", creditsCharged));

        return new EnrichmentOutcome(
                List.copyOf(byId.values()), creditsCharged, enrichedCount, failedCount);
    }

    /** Everything the caller needs to report what happened and what it cost. */
    public record FetchOutcome(
            List<Prospect> prospects,
            int prospectsFound,
            int duplicatesRemoved,
            int recordsWithoutDeduplicationKey,
            int prospectsEnriched,
            int enrichmentFailures,
            int searchCreditsCharged,
            int revealCreditsCharged,
            int estimatedRevealCredits) {

        public int totalCreditsCharged() {
            return searchCreditsCharged + revealCreditsCharged;
        }
    }

    private record SearchOutcome(List<Prospect> prospects, int creditsCharged) {}

    private record EnrichmentOutcome(
            List<Prospect> prospects, int creditsCharged, int enrichedCount, int failedCount) {}
}
