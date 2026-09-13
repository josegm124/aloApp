package com.cead.prospect.infrastructure.lusha;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.prospect.application.port.LushaSecretName;
import com.cead.prospect.config.LushaHttpClientConfig;
import com.cead.prospect.config.LushaProperties;
import com.cead.prospect.domain.model.lusha.CompanySizeRange;
import com.cead.prospect.domain.model.lusha.Prospect;
import com.cead.prospect.domain.model.lusha.ProspectEnrichmentResult;
import com.cead.prospect.domain.model.lusha.ProspectSearchCriteria;
import com.cead.prospect.domain.model.lusha.ProspectSearchResult;
import com.cead.prospect.domain.model.lusha.RevealField;
import com.cead.prospect.exception.CreditRiskException;
import com.cead.prospect.exception.ErrorCode;
import com.cead.prospect.exception.ExternalApiException;
import com.cead.prospect.exception.ValidationException;
import com.cead.prospect.infrastructure.http.ProviderErrorTranslator;
import com.cead.prospect.infrastructure.http.RetryExecutor;
import com.cead.prospect.support.FakeSecretProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Transport-level behaviour of the Lusha adapter.
 *
 * <p>The assertions that matter most here are about money: that enrichment is never repeated, that
 * a 402 stops everything, and that filters the caller did not set are not silently sent.
 */
class LushaHttpClientTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private MockWebServer server;
    private LushaHttpClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        client = buildClient(properties(2));
    }

    @AfterEach
    void tearDown() throws IOException {
        server.shutdown();
    }

    private LushaProperties properties(int maxRetries) {
        return new LushaProperties(
                server.url("/").toString(),
                Duration.ofSeconds(2),
                Duration.ofSeconds(5),
                50,
                10,
                1000,
                100,
                maxRetries,
                Duration.ofMillis(5),
                null);
    }

    private LushaHttpClient buildClient(LushaProperties properties) {
        var secrets = new FakeSecretProvider().with(LushaSecretName.LUSHA_API_KEY, "secret-key");
        var restClient = new LushaHttpClientConfig().lushaRestClient(properties);
        var responseMapper = new LushaResponseMapper();
        var translator = new ProviderErrorTranslator();
        var retry = new RetryExecutor();
        var catalog =
                new LushaFilterCatalog(
                        restClient, properties, secrets, responseMapper, translator, retry);
        return new LushaHttpClient(
                restClient,
                properties,
                secrets,
                new LushaRequestMapper(),
                responseMapper,
                catalog,
                translator,
                retry);
    }

    private MockResponse json(String body) {
        return new MockResponse().setHeader("Content-Type", "application/json").setBody(body);
    }

    private ProspectSearchCriteria jobTitleCriteria() {
        return new ProspectSearchCriteria(
                List.of("CTO"), null, null, null, null, null, null, null, null, null, null);
    }

    @Test
    @DisplayName("sends the API key in the api_key header, never as a query parameter")
    void sendsApiKeyHeader() throws InterruptedException {
        server.enqueue(json("{\"requestId\":\"r1\",\"results\":[]}"));

        client.search(jobTitleCriteria(), 0, 50);

        RecordedRequest request = server.takeRequest();
        assertThat(request.getHeader("api_key")).isEqualTo("secret-key");
        assertThat(request.getPath()).doesNotContain("secret-key");
    }

    @Test
    @DisplayName("only the filters actually supplied appear in the request body")
    void omitsUnsuppliedFilters() throws Exception {
        server.enqueue(json("{\"requestId\":\"r1\",\"results\":[]}"));

        client.search(
                new ProspectSearchCriteria(
                        List.of("CTO"),
                        null,
                        null,
                        List.of("Cybersecurity"),
                        null,
                        null,
                        null,
                        List.of(new CompanySizeRange(51, 500)),
                        null,
                        null,
                        null),
                0,
                50);

        JsonNode body = JSON.readTree(server.takeRequest().getBody().readUtf8());

        assertThat(body.at("/pagination/page").asInt()).isZero();
        assertThat(body.at("/pagination/size").asInt()).isEqualTo(50);
        assertThat(body.at("/filters/contacts/include/jobTitles/0").asText()).isEqualTo("CTO");

        // Industry is a COMPANY filter in Lusha, not a contact one.
        assertThat(body.at("/filters/companies/include/industriesLabels/0").asText())
                .isEqualTo("Cybersecurity");
        assertThat(body.at("/filters/companies/include/sizes/0/min").asInt()).isEqualTo(51);

        // Filters that were not supplied must be absent, not present-and-empty.
        assertThat(body.at("/filters/contacts/include/departments").isMissingNode()).isTrue();
        assertThat(body.at("/filters/contacts/include/countries").isMissingNode()).isTrue();
        assertThat(body.at("/filters/contacts/exclude").isMissingNode()).isTrue();
    }

    @Test
    @DisplayName("maps a search preview, including what it would cost to reveal it")
    void mapsSearchPreview() {
        server.enqueue(
                json(
                        """
                        {"requestId":"r1",
                         "pagination":{"page":0,"size":50,"total":670},
                         "billing":{"creditsCharged":2,"resultsReturned":1},
                         "results":[
                           {"id":"670138733","firstName":"Ting","lastName":"Tsou",
                            "jobTitle":{"title":"CTO","departments":["Engineering"],
                                        "seniority":"C-Level"},
                            "company":{"id":"1","name":"Acme","domain":"acme.com"},
                            "location":{"country":"United States","city":"Austin"},
                            "has":["emails","phones"],
                            "canReveal":[{"field":"emails","credits":1},
                                         {"field":"phones","credits":2}]}]}"""));

        ProspectSearchResult result = client.search(jobTitleCriteria(), 0, 50);

        assertThat(result.requestId()).isEqualTo("r1");
        assertThat(result.totalAvailable()).isEqualTo(670);
        assertThat(result.creditsCharged()).isEqualTo(2);

        Prospect prospect = result.prospects().get(0);
        assertThat(prospect.lushaContactId()).isEqualTo("670138733");
        assertThat(prospect.jobTitle()).isEqualTo("CTO");
        assertThat(prospect.companyName()).isEqualTo("Acme");
        assertThat(prospect.revealed()).isFalse();
        assertThat(prospect.email()).isNull();
        assertThat(prospect.availableDataPoints()).containsExactly("emails", "phones");
        assertThat(prospect.estimatedRevealCredits()).isEqualTo(3);
    }

    @Test
    @DisplayName("maps an enriched contact, keeping extra emails and phones")
    void mapsEnrichedContact() {
        server.enqueue(
                json(
                        """
                        {"requestId":"r2","billing":{"creditsCharged":2},
                         "results":[
                           {"id":"1","firstName":"Ting","lastName":"Tsou","fullName":"Ting Tsou",
                            "jobTitle":{"title":"CTO","seniority":"C-Level"},
                            "company":{"name":"Acme","domain":"acme.com","industry":"Software"},
                            "emails":[{"email":"ting@acme.com","type":"work","confidence":"high"},
                                      {"email":"t@personal.com","type":"personal"}],
                            "phones":[{"number":"+15551234567","type":"mobile","doNotCall":false}]}]}"""));

        ProspectEnrichmentResult result =
                client.enrich(List.of("1"), List.of(RevealField.EMAILS, RevealField.PHONES));

        Prospect prospect = result.prospects().get(0);
        assertThat(prospect.revealed()).isTrue();
        assertThat(prospect.email()).isEqualTo("ting@acme.com");
        assertThat(prospect.emailConfidence()).isEqualTo("high");
        assertThat(prospect.additionalEmails()).containsExactly("t@personal.com");
        assertThat(prospect.phone()).isEqualTo("+15551234567");
        assertThat(prospect.doNotCall()).isFalse();
        assertThat(result.creditsCharged()).isEqualTo(2);
    }

    @Test
    @DisplayName("enrichment sends the reveal list that was asked for, and nothing more")
    void enrichSendsExplicitRevealList() throws Exception {
        server.enqueue(json("{\"requestId\":\"r2\",\"results\":[]}"));

        client.enrich(List.of("1", "2"), List.of(RevealField.EMAILS));

        JsonNode body = JSON.readTree(server.takeRequest().getBody().readUtf8());
        assertThat(body.at("/ids/0").asText()).isEqualTo("1");
        assertThat(body.at("/reveal").toString()).isEqualTo("[\"emails\"]");
    }

    @Test
    @DisplayName("enrichment is NEVER retried, even on a 5xx that search would retry")
    void enrichIsNeverRetried() {
        client = buildClient(properties(3));
        server.enqueue(new MockResponse().setResponseCode(503).setBody("{\"message\":\"down\"}"));

        assertThatThrownBy(() -> client.enrich(List.of("1"), List.of(RevealField.EMAILS)))
                .isInstanceOf(ExternalApiException.class);

        // Exactly one attempt: a repeat could be charged again for the same contacts.
        assertThat(server.getRequestCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("search DOES retry a 5xx, because a failed search returned nothing to bill")
    void searchRetriesServerErrors() {
        client = buildClient(properties(2));
        server.enqueue(new MockResponse().setResponseCode(503).setBody("{\"message\":\"down\"}"));
        server.enqueue(json("{\"requestId\":\"r1\",\"results\":[]}"));

        ProspectSearchResult result = client.search(jobTitleCriteria(), 0, 50);

        assertThat(result.requestId()).isEqualTo("r1");
        assertThat(server.getRequestCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("HTTP 402 becomes LUSHA_CREDIT_RISK and is not retried")
    void paymentRequiredBecomesCreditRisk() {
        client = buildClient(properties(3));
        server.enqueue(
                new MockResponse()
                        .setResponseCode(402)
                        .setHeader("Content-Type", "application/json")
                        .setBody("{\"statusCode\":402,\"message\":\"Insufficient credits\"}"));

        assertThatThrownBy(() -> client.search(jobTitleCriteria(), 0, 50))
                .isInstanceOf(CreditRiskException.class)
                .extracting(e -> ((CreditRiskException) e).errorCode())
                .isEqualTo(ErrorCode.LUSHA_CREDIT_RISK);

        assertThat(server.getRequestCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("a failure reported inside a 200 body is still a failure")
    void inBandErrorIsDetected() {
        server.enqueue(json("{\"statusCode\":402,\"message\":\"Credit limit reached\"}"));

        assertThatThrownBy(() -> client.search(jobTitleCriteria(), 0, 50))
                .isInstanceOf(CreditRiskException.class);
    }

    @Test
    @DisplayName("401 becomes AUTHENTICATION_ERROR")
    void unauthorizedIsMapped() {
        server.enqueue(
                new MockResponse()
                        .setResponseCode(401)
                        .setBody("{\"statusCode\":401,\"message\":\"Invalid API key\"}"));

        assertThatThrownBy(() -> client.search(jobTitleCriteria(), 0, 50))
                .isInstanceOf(ExternalApiException.class)
                .extracting(e -> ((ExternalApiException) e).errorCode())
                .isEqualTo(ErrorCode.AUTHENTICATION_ERROR);
    }

    @Test
    @DisplayName("enriching with an empty reveal list is refused locally, before any call")
    void emptyRevealIsRefusedWithoutCallingLusha() {
        assertThatThrownBy(() -> client.enrich(List.of("1"), List.of()))
                .isInstanceOf(CreditRiskException.class)
                .hasMessageContaining("every available data point");

        assertThat(server.getRequestCount()).isZero();
    }

    @Test
    @DisplayName("a batch above Lusha's 100-id limit is refused locally")
    void oversizedBatchIsRefusedWithoutCallingLusha() {
        List<String> ids = java.util.stream.IntStream.range(0, 101).mapToObj(String::valueOf).toList();

        assertThatThrownBy(() -> client.enrich(ids, List.of(RevealField.EMAILS)))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("at most 100");

        assertThat(server.getRequestCount()).isZero();
    }

    @Test
    @DisplayName("an out-of-range page size is refused locally")
    void invalidPageSizeIsRefusedWithoutCallingLusha() {
        assertThatThrownBy(() -> client.search(jobTitleCriteria(), 0, 500))
                .isInstanceOf(ValidationException.class);

        assertThat(server.getRequestCount()).isZero();
    }

    @Test
    @DisplayName("filter discovery normalises both object and string value shapes")
    void filterValuesHandlesBothShapes() {
        server.enqueue(
                json("{\"values\":[{\"id\":4,\"name\":\"Director\"},{\"id\":5,\"name\":\"Vice President\"}]}"));

        List<com.cead.prospect.application.port.LushaClient.FilterValue> values =
                client.filterValues("seniority", null);

        assertThat(values).hasSize(2);
        assertThat(values.get(0).label()).isEqualTo("Director");
        assertThat(values.get(0).id()).isEqualTo(4);
    }

    @Test
    @DisplayName("an unknown seniority is rejected before the paid search runs")
    void unknownSeniorityIsRejectedBeforeSearch() {
        server.enqueue(json("{\"values\":[{\"id\":4,\"name\":\"Director\"}]}"));

        assertThatThrownBy(
                        () ->
                                client.search(
                                        new ProspectSearchCriteria(
                                                null, List.of("Supreme Overlord"), null, null, null,
                                                null, null, null, null, null, null),
                                        0,
                                        50))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("Director");

        // Only the free discovery call was made; the billable search never happened.
        assertThat(server.getRequestCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("a known seniority is translated to Lusha's numeric id")
    void seniorityNameIsTranslatedToId() throws Exception {
        server.enqueue(json("{\"values\":[{\"id\":4,\"name\":\"Director\"}]}"));
        server.enqueue(json("{\"requestId\":\"r1\",\"results\":[]}"));

        client.search(
                new ProspectSearchCriteria(
                        null, List.of("director"), null, null, null, null, null, null, null, null,
                        null),
                0,
                50);

        server.takeRequest(); // discovery
        JsonNode body = JSON.readTree(server.takeRequest().getBody().readUtf8());
        assertThat(body.at("/filters/contacts/include/seniorityIds/0").asInt()).isEqualTo(4);
    }

    @Test
    @DisplayName("a search preview keeps the per-contact, per-field canReveal breakdown, not just the summed total")
    void searchPreservesPerContactCanRevealBreakdown() {
        server.enqueue(
                json(
                        """
                        {"requestId":"r1","results":[
                           {"id":"670138733",
                            "canReveal":[{"field":"emails","credits":1},{"field":"phones","credits":2}]}]}"""));

        ProspectSearchResult result = client.search(jobTitleCriteria(), 0, 50);

        assertThat(result.canRevealByContactId().get("670138733"))
                .containsEntry(RevealField.EMAILS, 1)
                .containsEntry(RevealField.PHONES, 2);
    }

    @Test
    @DisplayName("account usage maps the live-discovered field names, never inventing a creditScope")
    void getCreditUsageMapsRealFieldNames() {
        server.enqueue(
                json(
                        """
                        {"credits":{"total":14411,"used":13463,"remaining":948},
                         "rateLimits":{"minute":{"limit":50,"used":1,"remaining":49,"resetsAt":"2026-09-13T20:04:47.594Z"}},
                         "plan":{"category":"professional","renewalType":"year"},
                         "pricing":{"revealEmail":{"credits":1,"perQuantity":1,"tools":["contacts_search"]}}}"""));

        var usage = client.getCreditUsage();

        assertThat(usage.creditsTotal()).isEqualTo(14411L);
        assertThat(usage.creditsUsed()).isEqualTo(13463L);
        assertThat(usage.creditsAvailable()).isEqualTo(948L);
        assertThat(usage.creditScope()).isEqualTo(com.cead.prospect.domain.model.lusha.CreditScope.UNKNOWN);
    }

    @Test
    @DisplayName("account usage is a GET request carrying the api_key header, never a query parameter")
    void getCreditUsageIsAGetRequestWithApiKeyHeader() throws InterruptedException {
        server.enqueue(json("{\"credits\":{\"total\":100,\"used\":0,\"remaining\":100}}"));

        client.getCreditUsage();

        RecordedRequest request = server.takeRequest();
        assertThat(request.getMethod()).isEqualTo("GET");
        assertThat(request.getHeader("api_key")).isEqualTo("secret-key");
        assertThat(request.getPath()).doesNotContain("secret-key");
    }
}
