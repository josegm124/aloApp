package com.cead.prospect.infrastructure.lusha;

import com.cead.prospect.application.port.LushaClient;
import com.cead.prospect.application.port.LushaSecretName;
import com.cead.prospect.application.port.SecretProvider;
import com.cead.prospect.config.LushaHttpClientConfig;
import com.cead.prospect.config.LushaProperties;
import com.cead.prospect.exception.ErrorCode;
import com.cead.prospect.exception.ValidationException;
import com.cead.prospect.infrastructure.http.ProviderErrorTranslator;
import com.cead.prospect.infrastructure.http.RetryExecutor;
import com.cead.prospect.infrastructure.http.RetrySpec;
import com.cead.prospect.infrastructure.lusha.dto.LushaDtos;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * Discovers and caches the filter values Lusha accepts.
 *
 * <p>Exists for one specific reason: Lusha filters seniority by numeric id, while a person — or an
 * LLM acting for one — naturally says "CISO" or "Vice President". Hard-coding a name-to-id table
 * would be a silent liability the day Lusha changes it, so the mapping is fetched from Lusha's own
 * free discovery endpoint instead.
 *
 * <p>It owns the HTTP call rather than delegating to {@code LushaHttpClient} because the client
 * needs the catalogue to build a search request; putting the call here breaks that cycle.
 *
 * <p>Values are cached for the process lifetime. They change rarely, the endpoint is free but not
 * instant, and a search must not pay a discovery round trip on every page.
 */
@Component
public class LushaFilterCatalog {

    private static final String PROVIDER = "LUSHA";
    private static final String API_KEY_HEADER = "api_key";

    /** Lusha's contact filter types that need no search query. */
    public static final List<String> QUERYLESS_CONTACT_FILTERS =
            List.of("departments", "seniority", "existingDataPoints", "countries");

    private final RestClient restClient;
    private final LushaProperties properties;
    private final SecretProvider secretProvider;
    private final LushaResponseMapper responseMapper;
    private final ProviderErrorTranslator errorTranslator;
    private final RetryExecutor retryExecutor;

    private final Map<String, List<LushaClient.FilterValue>> cache = new ConcurrentHashMap<>();

    public LushaFilterCatalog(
            @Qualifier(LushaHttpClientConfig.LUSHA_CLIENT) RestClient restClient,
            LushaProperties properties,
            SecretProvider secretProvider,
            LushaResponseMapper responseMapper,
            ProviderErrorTranslator errorTranslator,
            RetryExecutor retryExecutor) {
        this.restClient = restClient;
        this.properties = properties;
        this.secretProvider = secretProvider;
        this.responseMapper = responseMapper;
        this.errorTranslator = errorTranslator;
        this.retryExecutor = retryExecutor;
    }

    /**
     * Returns the accepted values for a filter type.
     *
     * <p>Only query-less lookups are cached; a query-scoped result is specific to that query.
     */
    public List<LushaClient.FilterValue> values(String filterType, String query) {
        if (query == null || query.isBlank()) {
            return cache.computeIfAbsent(filterType, type -> fetch(type, null));
        }
        return fetch(filterType, query);
    }

    /**
     * Maps seniority names to the numeric ids Lusha expects.
     *
     * @throws ValidationException naming the accepted values when one cannot be matched. Failing
     *     here is the point: an unrecognised seniority silently dropped from the filter would widen
     *     the search and be billed for results nobody asked for.
     */
    public List<Integer> resolveSeniorityIds(List<String> seniorityNames) {
        if (seniorityNames == null || seniorityNames.isEmpty()) {
            return List.of();
        }

        List<LushaClient.FilterValue> accepted = values("seniority", null);
        if (accepted.isEmpty()) {
            throw new ValidationException(
                    "Could not retrieve the list of seniority values from Lusha, so the seniority"
                            + " filter cannot be applied safely. Retry, or remove the seniority"
                            + " filter.",
                    "seniority filter discovery returned no values");
        }

        Map<String, Integer> byLabel =
                accepted.stream()
                        .filter(v -> v.label() != null && v.id() != null)
                        .collect(
                                Collectors.toMap(
                                        v -> v.label().toLowerCase(Locale.ROOT),
                                        LushaClient.FilterValue::id,
                                        (first, second) -> first));

        if (byLabel.isEmpty()) {
            throw new ValidationException(
                    "Lusha returned seniority values without numeric ids, so they cannot be used as"
                            + " a filter. Remove the seniority filter and narrow the search with"
                            + " jobTitles instead.",
                    "seniority discovery returned labels without ids");
        }

        List<String> unknown =
                seniorityNames.stream()
                        .filter(name -> !byLabel.containsKey(name.strip().toLowerCase(Locale.ROOT)))
                        .toList();

        if (!unknown.isEmpty()) {
            throw new ValidationException(
                    "Unknown seniority value(s): %s. Accepted values: %s."
                            .formatted(
                                    String.join(", ", unknown),
                                    accepted.stream()
                                            .map(LushaClient.FilterValue::label)
                                            .sorted()
                                            .collect(Collectors.joining(", "))),
                    "seniority names not present in Lusha's filter catalogue");
        }

        return seniorityNames.stream()
                .map(name -> byLabel.get(name.strip().toLowerCase(Locale.ROOT)))
                .distinct()
                .toList();
    }

    private List<LushaClient.FilterValue> fetch(String filterType, String query) {
        StringBuilder path =
                new StringBuilder("/v3/contacts/prospecting/filters/").append(filterType);
        if (query != null && !query.isBlank()) {
            path.append("?query=")
                    .append(URLEncoder.encode(query.strip(), StandardCharsets.UTF_8));
        }

        LushaDtos.FilterValuesResponse response =
                retryExecutor.execute(
                        "lushaFilterValues",
                        // Discovery consumes no credits, so retrying costs only time.
                        RetrySpec.of(properties.maxRetries(), properties.retryInitialBackoff()),
                        () ->
                                call(
                                        () ->
                                                restClient
                                                        .get()
                                                        .uri(path.toString())
                                                        .header(
                                                                API_KEY_HEADER,
                                                                secretProvider.require(
                                                                        LushaSecretName.LUSHA_API_KEY))
                                                        .accept(MediaType.APPLICATION_JSON)
                                                        .retrieve()
                                                        .onStatus(
                                                                HttpStatusCode::isError,
                                                                (req, res) -> {
                                                                    throw errorTranslator.translate(
                                                                            res,
                                                                            PROVIDER,
                                                                            "lushaFilterValues",
                                                                            ErrorCode
                                                                                    .EXTERNAL_API_ERROR);
                                                                })
                                                        .body(LushaDtos.FilterValuesResponse.class),
                                        "lushaFilterValues"));

        return responseMapper.toFilterValues(response);
    }

    private <T> T call(Supplier<T> request, String operation) {
        try {
            return request.get();
        } catch (ResourceAccessException e) {
            throw errorTranslator.transportFailure(PROVIDER, operation, e);
        }
    }
}
