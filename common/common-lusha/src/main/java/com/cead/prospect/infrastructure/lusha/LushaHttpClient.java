package com.cead.prospect.infrastructure.lusha;

import com.cead.prospect.application.port.LushaClient;
import com.cead.prospect.application.port.LushaSecretName;
import com.cead.prospect.application.port.SecretProvider;
import com.cead.prospect.config.LushaHttpClientConfig;
import com.cead.prospect.config.LushaProperties;
import com.cead.prospect.domain.model.lusha.Prospect;
import com.cead.prospect.domain.model.lusha.ProspectEnrichmentResult;
import com.cead.prospect.domain.model.lusha.ProspectSearchCriteria;
import com.cead.prospect.domain.model.lusha.ProspectSearchResult;
import com.cead.prospect.domain.model.lusha.ProviderCreditUsage;
import com.cead.prospect.domain.model.lusha.RevealField;
import com.cead.prospect.exception.CreditRiskException;
import com.cead.prospect.exception.ErrorCode;
import com.cead.prospect.exception.ExternalApiException;
import com.cead.prospect.exception.ValidationException;
import com.cead.prospect.infrastructure.http.ProviderErrorTranslator;
import com.cead.prospect.infrastructure.http.RetryExecutor;
import com.cead.prospect.infrastructure.http.RetrySpec;
import com.cead.prospect.infrastructure.lusha.dto.LushaDtos;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * Lusha API v3 adapter.
 *
 * <p>Every decision in this class is shaped by the fact that Lusha calls cost money.
 *
 * <ul>
 *   <li><b>Enrichment is never retried.</b> {@link RetrySpec#never()} on that path is not a tuning
 *       choice; a repeat after a timeout could be billed twice for the same contacts, because we
 *       cannot know whether the first request completed server-side.
 *   <li><b>Search retries at most once</b>, and only on 429/5xx, where nothing was returned and so
 *       nothing was charged.
 *   <li><b>Batch size is capped at Lusha's documented 100 ids</b> and rejected locally rather than
 *       discovering the limit through a failed — but possibly partially billed — call.
 *   <li><b>An in-band failure is treated as a failure.</b> Lusha can answer HTTP 200 with a
 *       {@code statusCode} in the body; ignoring that would let a 402 "out of credits" look like an
 *       empty result set.
 * </ul>
 */
@Component
public class LushaHttpClient implements LushaClient {

    private static final Logger log = LoggerFactory.getLogger(LushaHttpClient.class);
    private static final String PROVIDER = "LUSHA";
    private static final String API_KEY_HEADER = "api_key";

    private final RestClient restClient;
    private final LushaProperties properties;
    private final SecretProvider secretProvider;
    private final LushaRequestMapper requestMapper;
    private final LushaResponseMapper responseMapper;
    private final LushaFilterCatalog filterCatalog;
    private final ProviderErrorTranslator errorTranslator;
    private final RetryExecutor retryExecutor;

    public LushaHttpClient(
            @Qualifier(LushaHttpClientConfig.LUSHA_CLIENT) RestClient restClient,
            LushaProperties properties,
            SecretProvider secretProvider,
            LushaRequestMapper requestMapper,
            LushaResponseMapper responseMapper,
            LushaFilterCatalog filterCatalog,
            ProviderErrorTranslator errorTranslator,
            RetryExecutor retryExecutor) {
        this.restClient = restClient;
        this.properties = properties;
        this.secretProvider = secretProvider;
        this.requestMapper = requestMapper;
        this.responseMapper = responseMapper;
        this.filterCatalog = filterCatalog;
        this.errorTranslator = errorTranslator;
        this.retryExecutor = retryExecutor;
    }

    @Override
    public ProspectSearchResult search(
            ProspectSearchCriteria criteria, int page, int pageSize) {

        // Lusha rejects anything outside these bounds; catching it here avoids a wasted round trip.
        if (pageSize < 10 || pageSize > 100) {
            throw new ValidationException(
                    "Lusha requires a page size between 10 and 100 (got %d).".formatted(pageSize));
        }
        if (page < 0 || page > 1000) {
            throw new ValidationException(
                    "Lusha requires a page index between 0 and 1000 (got %d).".formatted(page));
        }

        List<Integer> seniorityIds = filterCatalog.resolveSeniorityIds(criteria.seniorities());
        LushaDtos.ProspectingRequest request =
                requestMapper.toProspectingRequest(criteria, seniorityIds, page, pageSize);

        LushaDtos.ProspectingResponse response =
                retryExecutor.execute(
                        "lushaSearch",
                        // Safe to repeat: a 429 or 5xx returned no results, so nothing was billed.
                        RetrySpec.of(properties.maxRetries(), properties.retryInitialBackoff()),
                        () ->
                                call(
                                        () ->
                                                post(
                                                        "/v3/contacts/prospecting",
                                                        request,
                                                        LushaDtos.ProspectingResponse.class,
                                                        "lushaSearch"),
                                        "lushaSearch"));

        if (response == null) {
            return new ProspectSearchResult(null, List.of(), page, pageSize, 0, 0, Map.of());
        }
        failIfInBandError(response.statusCode(), response.message(), "lushaSearch");

        List<Prospect> prospects =
                response.results() == null
                        ? List.of()
                        : response.results().stream().map(responseMapper::toProspect).toList();

        return new ProspectSearchResult(
                response.requestId(),
                prospects,
                page,
                pageSize,
                response.pagination() == null ? null : response.pagination().total(),
                creditsOf(response.billing()),
                responseMapper.toCanRevealByContactId(response.results()));
    }

    @Override
    public ProspectEnrichmentResult enrich(List<String> contactIds, List<RevealField> reveal) {
        if (contactIds == null || contactIds.isEmpty()) {
            throw new ValidationException("Enrichment requires at least one contact id.");
        }
        if (contactIds.size() > properties.enrichBatchSize()) {
            throw new ValidationException(
                    "Lusha accepts at most %d ids per enrichment call (got %d)."
                            .formatted(properties.enrichBatchSize(), contactIds.size()));
        }
        if (reveal == null || reveal.isEmpty()) {
            // Omitting `reveal` makes Lusha unlock everything it has — the most expensive outcome.
            // Requiring it explicitly turns an accidental maximum charge into a validation error.
            throw new CreditRiskException(
                    "Enrichment was requested without naming which fields to reveal. Lusha would"
                            + " unlock every available data point and charge for each. Specify"
                            + " EMAILS, PHONES, or both.",
                    "empty reveal list rejected before calling /v3/contacts/enrich");
        }

        LushaDtos.EnrichRequest request =
                new LushaDtos.EnrichRequest(
                        contactIds, reveal.stream().map(RevealField::wireValue).toList(), null);

        log.info(
                "lusha enrich starting contacts={} reveal={}",
                contactIds.size(),
                reveal.stream().map(RevealField::wireValue).toList());

        LushaDtos.EnrichResponse response =
                retryExecutor.execute(
                        "lushaEnrich",
                        // NEVER retried: a repeat may be charged again for the same contacts.
                        RetrySpec.never(),
                        () ->
                                call(
                                        () ->
                                                post(
                                                        "/v3/contacts/enrich",
                                                        request,
                                                        LushaDtos.EnrichResponse.class,
                                                        "lushaEnrich"),
                                        "lushaEnrich"));

        if (response == null) {
            return new ProspectEnrichmentResult(null, List.of(), 0);
        }
        failIfInBandError(response.statusCode(), response.message(), "lushaEnrich");

        List<Prospect> prospects =
                response.results() == null
                        ? List.of()
                        : response.results().stream().map(responseMapper::toProspect).toList();

        int credits = creditsOf(response.billing());
        log.info(
                "lusha enrich finished contacts={} returned={} creditsCharged={}",
                contactIds.size(),
                prospects.size(),
                credits);

        return new ProspectEnrichmentResult(response.requestId(), prospects, credits);
    }

    @Override
    public List<FilterValue> filterValues(String filterType, String query) {
        // Discovery and its cache live in the catalogue; this method only exposes them through the
        // port so callers do not need to know about a second collaborator.
        return filterCatalog.values(filterType, query);
    }

    @Override
    public ProviderCreditUsage getCreditUsage() {
        // Read-only, never billed (confirmed during F005's live discovery) - a plain GET, retried
        // the same as search since nothing here can ever be double-charged.
        LushaDtos.AccountUsageResponse response =
                retryExecutor.execute(
                        "lushaAccountUsage",
                        RetrySpec.of(properties.maxRetries(), properties.retryInitialBackoff()),
                        () -> call(() -> get(properties.accountUsagePath(), LushaDtos.AccountUsageResponse.class, "lushaAccountUsage"), "lushaAccountUsage"));

        if (response != null) {
            failIfInBandError(response.statusCode(), response.message(), "lushaAccountUsage");
        }
        return responseMapper.toProviderCreditUsage(response);
    }

    private <T> T post(String path, Object body, Class<T> type, String operation) {
        return restClient
                .post()
                .uri(path)
                .header(API_KEY_HEADER, apiKey())
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .onStatus(
                        HttpStatusCode::isError,
                        (req, res) -> {
                            throw errorTranslator.translate(
                                    res, PROVIDER, operation, ErrorCode.EXTERNAL_API_ERROR);
                        })
                .body(type);
    }

    private <T> T get(String path, Class<T> type, String operation) {
        return restClient
                .get()
                .uri(path)
                .header(API_KEY_HEADER, apiKey())
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .onStatus(
                        HttpStatusCode::isError,
                        (req, res) -> {
                            throw errorTranslator.translate(
                                    res, PROVIDER, operation, ErrorCode.EXTERNAL_API_ERROR);
                        })
                .body(type);
    }

    /**
     * Lusha sometimes reports a failure inside a 200 response. Translating it to the same exception
     * an HTTP-level failure produces keeps callers from having to check twice.
     */
    private void failIfInBandError(Integer statusCode, String message, String operation) {
        if (statusCode == null || statusCode == 200) {
            return;
        }
        if (statusCode == 402) {
            throw new CreditRiskException(
                    "Lusha reported insufficient credits. No data was returned.",
                    "%s -> in-band statusCode=402".formatted(operation));
        }
        throw new ExternalApiException(
                statusCode == 401 || statusCode == 403
                        ? ErrorCode.AUTHENTICATION_ERROR
                        : ErrorCode.EXTERNAL_API_ERROR,
                PROVIDER,
                statusCode,
                "Lusha reported an error (status %d).".formatted(statusCode),
                "%s -> in-band statusCode=%d message=%s"
                        .formatted(
                                operation,
                                statusCode,
                                com.cead.prospect.infrastructure.logging.LogSanitizer.sanitize(
                                        message)));
    }

    private int creditsOf(LushaDtos.Billing billing) {
        return billing == null || billing.creditsCharged() == null ? 0 : billing.creditsCharged();
    }

    private String apiKey() {
        return secretProvider.require(LushaSecretName.LUSHA_API_KEY);
    }

    private <T> T call(Supplier<T> request, String operation) {
        try {
            return request.get();
        } catch (ResourceAccessException e) {
            throw errorTranslator.transportFailure(PROVIDER, operation, e);
        }
    }
}
