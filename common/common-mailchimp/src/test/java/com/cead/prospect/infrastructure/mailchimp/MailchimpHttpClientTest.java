package com.cead.prospect.infrastructure.mailchimp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.prospect.application.port.MailchimpSecretName;
import com.cead.prospect.config.MailchimpHttpClientConfig;
import com.cead.prospect.config.MailchimpAudienceDefaultsProperties;
import com.cead.prospect.config.MailchimpProperties;
import com.cead.prospect.domain.model.mailchimp.AudienceSummary;
import com.cead.prospect.domain.model.mailchimp.AutomationEmailSummary;
import com.cead.prospect.domain.model.mailchimp.AutomationWorkflowSummary;
import com.cead.prospect.domain.model.mailchimp.CampaignQuery;
import com.cead.prospect.domain.model.mailchimp.CampaignStatistics;
import com.cead.prospect.domain.model.mailchimp.CampaignSummary;
import com.cead.prospect.domain.model.mailchimp.MemberUpsert;
import com.cead.prospect.domain.model.mailchimp.MemberUpsertOutcome;
import com.cead.prospect.domain.model.mailchimp.RecipientActivity;
import com.cead.prospect.exception.ConfigurationException;
import com.cead.prospect.exception.ErrorCode;
import com.cead.prospect.exception.ExternalApiException;
import com.cead.prospect.exception.RateLimitException;
import com.cead.prospect.exception.ResourceNotFoundException;
import com.cead.prospect.infrastructure.http.ProviderErrorTranslator;
import com.cead.prospect.infrastructure.http.RetryExecutor;
import com.cead.prospect.support.FakeSecretProvider;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises the Mailchimp adapter against a real local HTTP server.
 *
 * <p>MockWebServer rather than a mocked {@code RestClient}: the things most likely to break here —
 * pagination arithmetic, the Basic auth header, status-code translation, retry behaviour — only
 * exist at the transport level, and a mocked client would assert nothing about them.
 *
 * <p>No test in this class ever contacts api.mailchimp.com.
 */
class MailchimpHttpClientTest {

    private MockWebServer server;
    private MailchimpHttpClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        client = buildClient(pageSize(2, 0));
    }

    @AfterEach
    void tearDown() throws IOException {
        server.shutdown();
    }

    private MailchimpProperties pageSize(int pageSize, int maxRetries) {
        return new MailchimpProperties(
                Duration.ofSeconds(2),
                Duration.ofSeconds(5),
                pageSize,
                maxRetries,
                Duration.ofMillis(10),
                10,
                true,
                server.url("/3.0").toString(),
                8);
    }

    private MailchimpHttpClient buildClient(MailchimpProperties properties) {
        return buildClient(properties, completeAudienceDefaults());
    }

    private MailchimpHttpClient buildClient(
            MailchimpProperties properties, MailchimpAudienceDefaultsProperties audienceDefaults) {
        var secrets =
                new FakeSecretProvider()
                        .with(MailchimpSecretName.MAILCHIMP_API_KEY, "test-key-us21")
                        .with(MailchimpSecretName.MAILCHIMP_SERVER_PREFIX, "us21");
        var resolver = new MailchimpCredentialsResolver(secrets, properties);
        return new MailchimpHttpClient(
                new MailchimpHttpClientConfig().mailchimpRestClient(properties),
                properties,
                resolver,
                new MailchimpResponseMapper(new MailchimpAudienceMergeFields()),
                new ProviderErrorTranslator(),
                new RetryExecutor(),
                audienceDefaults);
    }

    private MailchimpAudienceDefaultsProperties completeAudienceDefaults() {
        return new MailchimpAudienceDefaultsProperties(
                new MailchimpAudienceDefaultsProperties.Contact(
                        "Acme Inc", "123 Main St", "Springfield", "IL", "62704", "US"),
                "You are receiving this email because you are a contact of Acme Inc.",
                new MailchimpAudienceDefaultsProperties.CampaignDefaults(
                        "Acme Inc", "hello@acme.com", "Hello from Acme", "en"),
                false);
    }

    private MailchimpAudienceDefaultsProperties incompleteAudienceDefaults() {
        return new MailchimpAudienceDefaultsProperties(null, null, null, false);
    }

    @Test
    @DisplayName("follows offset pagination until a short page is returned")
    void listCampaignsPaginates() throws InterruptedException {
        server.enqueue(json("""
                {"total_items":3,"campaigns":[
                  {"id":"c1","status":"sent","emails_sent":10,"send_time":"2026-08-10T10:00:00+00:00",
                   "settings":{"title":"First","subject_line":"S1"},
                   "recipients":{"list_id":"L1","list_name":"Main"}},
                  {"id":"c2","status":"sent","emails_sent":20,"send_time":"2026-08-11T10:00:00+00:00",
                   "settings":{"title":"Second","subject_line":"S2"},
                   "recipients":{"list_id":"L1","list_name":"Main"}}]}"""));
        server.enqueue(json("""
                {"total_items":3,"campaigns":[
                  {"id":"c3","status":"sent","emails_sent":30,"send_time":"2026-08-12T10:00:00+00:00",
                   "settings":{"title":"Third","subject_line":"S3"},
                   "recipients":{"list_id":"L1","list_name":"Main"}}]}"""));

        List<CampaignSummary> campaigns = client.listCampaigns(CampaignQuery.sentCampaigns());

        assertThat(campaigns).hasSize(3);
        // Newest first, regardless of the order the pages arrived in.
        assertThat(campaigns).extracting(CampaignSummary::id).containsExactly("c3", "c2", "c1");

        RecordedRequest first = server.takeRequest();
        assertThat(first.getPath()).contains("count=2").contains("offset=0").contains("status=sent");
        RecordedRequest second = server.takeRequest();
        assertThat(second.getPath()).contains("offset=2");
    }

    @Test
    @DisplayName("sends HTTP Basic credentials and never the raw key")
    void sendsBasicAuth() throws InterruptedException {
        server.enqueue(json("{\"total_items\":0,\"campaigns\":[]}"));

        client.listCampaigns(CampaignQuery.sentCampaigns());

        String auth = server.takeRequest().getHeader("Authorization");
        assertThat(auth).startsWith("Basic ");
        String decoded =
                new String(
                        Base64.getDecoder().decode(auth.substring("Basic ".length())),
                        StandardCharsets.UTF_8);
        assertThat(decoded).isEqualTo("anystring:test-key-us21");
    }

    @Test
    @DisplayName("maps a campaign report, tolerating blocks Mailchimp omitted")
    void mapsReport() {
        server.enqueue(json("""
                {"id":"c1","campaign_title":"August blast","subject_line":"Hello",
                 "list_id":"L1","list_name":"Main","emails_sent":1000,"abuse_reports":2,
                 "unsubscribed":5,"send_time":"2026-08-12T10:00:00+00:00",
                 "bounces":{"hard_bounces":3,"soft_bounces":4,"syntax_errors":1},
                 "opens":{"opens_total":800,"unique_opens":500,"open_rate":0.5,
                          "last_open":"2026-08-13T09:00:00+00:00"},
                 "clicks":{"clicks_total":120,"unique_clicks":90,"unique_subscriber_clicks":85,
                           "click_rate":0.085},
                 "delivery_status":{"status":"delivered"}}"""));

        CampaignStatistics stats = client.fetchReport("c1");

        assertThat(stats.campaignTitle()).isEqualTo("August blast");
        assertThat(stats.emailsSent()).isEqualTo(1000);
        assertThat(stats.totalBounces()).isEqualTo(8);
        assertThat(stats.uniqueOpens()).isEqualTo(500);
        assertThat(stats.openRate()).isEqualTo(0.5);
        assertThat(stats.lastClick()).isNull();       // "clicks.last_click" was absent
        assertThat(stats.listOpenRate()).isZero();    // whole "list_stats" block was absent
        assertThat(stats.deliveryStatus()).isEqualTo("delivered");
    }

    @Test
    @DisplayName("condenses a recipient's event list into per-recipient counters")
    void condensesRecipientActivity() {
        server.enqueue(json("""
                {"campaign_id":"c1","total_items":1,"emails":[
                  {"campaign_id":"c1","list_id":"L1","email_id":"e1",
                   "email_address":"jane@acme.com",
                   "activity":[
                     {"action":"open","timestamp":"2026-08-12T10:05:00+00:00"},
                     {"action":"open","timestamp":"2026-08-12T11:05:00+00:00"},
                     {"action":"click","timestamp":"2026-08-12T12:05:00+00:00",
                      "url":"https://example.com/a"},
                     {"action":"click","timestamp":"2026-08-12T12:06:00+00:00",
                      "url":"https://example.com/a"}]}]}"""));

        List<RecipientActivity> activity = client.fetchRecipientActivity("c1", "August blast");

        assertThat(activity).hasSize(1);
        RecipientActivity jane = activity.get(0);
        assertThat(jane.opens()).isEqualTo(2);
        assertThat(jane.clicks()).isEqualTo(2);
        assertThat(jane.clickedUrls()).containsExactly("https://example.com/a"); // de-duplicated
        assertThat(jane.firstActivity()).isBefore(jane.lastActivity());
        assertThat(jane.company()).isEqualTo("acme.com");
    }

    @Test
    @DisplayName("an empty activity page is a normal result, not an error")
    void emptyActivityIsNotAnError() {
        server.enqueue(json("{\"campaign_id\":\"c1\",\"total_items\":0,\"emails\":[]}"));

        assertThat(client.fetchRecipientActivity("c1", "t")).isEmpty();
    }

    @Test
    @DisplayName("404 becomes CAMPAIGN_NOT_FOUND, not a generic upstream error")
    void notFoundIsMappedToCampaignNotFound() {
        server.enqueue(
                new MockResponse()
                        .setResponseCode(404)
                        .setHeader("Content-Type", "application/json")
                        .setBody(
                                """
                                {"type":"https://mailchimp.com/developer/marketing/docs/errors/",
                                 "title":"Resource Not Found","status":404,
                                 "detail":"The requested resource could not be found.",
                                 "instance":"abc"}"""));

        assertThatThrownBy(() -> client.fetchReport("missing"))
                .isInstanceOf(ResourceNotFoundException.class)
                .extracting(e -> ((ResourceNotFoundException) e).errorCode())
                .isEqualTo(ErrorCode.CAMPAIGN_NOT_FOUND);
    }

    @Test
    @DisplayName("401 becomes AUTHENTICATION_ERROR and is not retried")
    void unauthorizedIsNotRetried() {
        client = buildClient(pageSize(2, 3));
        server.enqueue(new MockResponse().setResponseCode(401).setBody("{\"title\":\"API Key Invalid\"}"));

        assertThatThrownBy(() -> client.fetchReport("c1"))
                .isInstanceOf(ExternalApiException.class)
                .extracting(e -> ((ExternalApiException) e).errorCode())
                .isEqualTo(ErrorCode.AUTHENTICATION_ERROR);

        assertThat(server.getRequestCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("retries a 429 and succeeds when the provider recovers")
    void retriesRateLimitThenSucceeds() {
        client = buildClient(pageSize(2, 2));
        server.enqueue(new MockResponse().setResponseCode(429).setHeader("Retry-After", "0"));
        server.enqueue(json("{\"id\":\"c1\",\"campaign_title\":\"Recovered\",\"emails_sent\":1}"));

        CampaignStatistics stats = client.fetchReport("c1");

        assertThat(stats.campaignTitle()).isEqualTo("Recovered");
        assertThat(server.getRequestCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("gives up with RATE_LIMIT_ERROR once retries are exhausted")
    void surfacesRateLimitAfterRetries() {
        client = buildClient(pageSize(2, 1));
        server.enqueue(new MockResponse().setResponseCode(429).setHeader("Retry-After", "0"));
        server.enqueue(new MockResponse().setResponseCode(429).setHeader("Retry-After", "0"));

        assertThatThrownBy(() -> client.fetchReport("c1"))
                .isInstanceOf(RateLimitException.class);

        assertThat(server.getRequestCount()).isEqualTo(2); // original + 1 retry
    }

    @Test
    @DisplayName("upsert addresses the member by MD5 of the lower-cased email")
    void upsertUsesSubscriberHash() throws InterruptedException {
        server.enqueue(json("{\"id\":\"m1\",\"email_address\":\"Jane@Acme.com\",\"status\":\"subscribed\"}"));

        MemberUpsertOutcome outcome =
                client.upsertMember(
                        "L1",
                        new MemberUpsert(
                                "Jane@Acme.com", "Jane", "Doe", "Acme", "CTO", null,
                                "subscribed", List.of()));

        assertThat(outcome.succeeded()).isTrue();
        RecordedRequest request = server.takeRequest();
        assertThat(request.getMethod()).isEqualTo("PUT");
        // MD5("jane@acme.com")
        assertThat(request.getPath())
                .isEqualTo("/3.0/lists/L1/members/" + MailchimpHttpClient.subscriberHash("jane@acme.com"));
        assertThat(request.getBody().readUtf8())
                .contains("\"status_if_new\":\"subscribed\"")
                .contains("\"COMPANY\":\"Acme\"");
    }

    @Test
    @DisplayName("a 400 on one contact fails that contact, it does not abort the batch")
    void perContactRejectionDoesNotThrow() {
        server.enqueue(
                new MockResponse()
                        .setResponseCode(400)
                        .setHeader("Content-Type", "application/json")
                        .setBody(
                                """
                                {"title":"Invalid Resource","status":400,
                                 "detail":"Please provide a valid email address."}"""));

        MemberUpsertOutcome outcome =
                client.upsertMember(
                        "L1",
                        new MemberUpsert(
                                "broken@@example.com", null, null, null, null, null,
                                "subscribed", List.of()));

        assertThat(outcome.status()).isEqualTo(MemberUpsertOutcome.ImportStatus.FAILED);
        assertThat(outcome.succeeded()).isFalse();
    }

    @Test
    @DisplayName("a 401 during import aborts, because every remaining contact would fail too")
    void authFailureDuringImportPropagates() {
        server.enqueue(new MockResponse().setResponseCode(401).setBody("{\"title\":\"API Key Invalid\"}"));

        assertThatThrownBy(
                        () ->
                                client.upsertMember(
                                        "L1",
                                        new MemberUpsert(
                                                "jane@acme.com", null, null, null, null, null,
                                                "subscribed", List.of())))
                .isInstanceOf(ExternalApiException.class);
    }

    @Test
    @DisplayName("lists customer-journey workflows with their audience")
    void listsAutomations() throws InterruptedException {
        server.enqueue(json("""
                {"total_items":1,"journeys":[
                  {"id":1171,"journey_name":"TXOne BD 4","status":"sending",
                   "list_id":"L1","list_name":"Main","created_at":"2026-08-01T10:00:00+00:00"}]}"""));

        List<AutomationWorkflowSummary> workflows = client.listAutomations();

        assertThat(workflows).hasSize(1);
        assertThat(workflows.get(0).id()).isEqualTo("1171");
        assertThat(workflows.get(0).title()).isEqualTo("TXOne BD 4");
        assertThat(workflows.get(0).listName()).isEqualTo("Main");
        assertThat(server.takeRequest().getPath()).contains("/customer-journeys/journeys");
    }

    @Test
    @DisplayName("lists only the send-email steps of a journey, skipping triggers/delays/conditions")
    void listsAutomationEmails() throws InterruptedException {
        server.enqueue(json("""
                {"total_items":3,"steps":[
                  {"step_type":"trigger","action_details":null},
                  {"step_type":"delay","action_details":null},
                  {"step_type":"action-send_email","action_details":{"email":
                    {"id":"e1","status":"sending","create_time":"2026-08-01T10:00:00+00:00",
                     "send_time":"2026-08-02T10:00:00+00:00",
                     "settings":{"title":"TXONE 2","subject_line":"Welcome"}}}}]}"""));

        List<AutomationEmailSummary> emails = client.listAutomationEmails("1171");

        assertThat(emails).hasSize(1);
        assertThat(emails.get(0).id()).isEqualTo("e1");
        assertThat(emails.get(0).workflowId()).isEqualTo("1171");
        assertThat(emails.get(0).title()).isEqualTo("TXONE 2");
        assertThat(emails.get(0).subjectLine()).isEqualTo("Welcome");
        assertThat(server.takeRequest().getPath()).contains("/customer-journeys/journeys/1171/steps");
    }

    @Test
    @DisplayName("an automation email's report is fetched exactly like a campaign's, by the same id")
    void automationEmailReportUsesTheSharedReportsEndpoint() {
        server.enqueue(json("""
                {"id":"e1","campaign_title":"TXONE 2","emails_sent":50,
                 "list_id":"L1","list_name":"Main"}"""));

        CampaignStatistics stats = client.fetchReport("e1");

        assertThat(stats.campaignId()).isEqualTo("e1");
        assertThat(stats.campaignTitle()).isEqualTo("TXONE 2");
    }

    @Test
    @DisplayName("404 on a missing workflow becomes AUTOMATION_NOT_FOUND")
    void missingWorkflowIsMappedToAutomationNotFound() {
        server.enqueue(
                new MockResponse()
                        .setResponseCode(404)
                        .setHeader("Content-Type", "application/json")
                        .setBody("""
                                {"title":"Resource Not Found","status":404,
                                 "detail":"The requested resource could not be found."}"""));

        assertThatThrownBy(() -> client.listAutomationEmails("missing"))
                .isInstanceOf(ResourceNotFoundException.class)
                .extracting(e -> ((ResourceNotFoundException) e).errorCode())
                .isEqualTo(ErrorCode.AUTOMATION_NOT_FOUND);
    }

    @Test
    @DisplayName("finds an audience by exact name, case-insensitively")
    void findsAudienceByName() {
        server.enqueue(json("""
                {"total_items":2,"lists":[
                  {"id":"L1","name":"Newsletter","stats":{"member_count":10}},
                  {"id":"L2","name":"CISO Prospects","stats":{"member_count":0}}]}"""));

        var found = client.findAudienceByName("ciso prospects");

        assertThat(found).isPresent();
        assertThat(found.get().id()).isEqualTo("L2");
    }

    @Test
    @DisplayName("reports no match rather than throwing when no audience has that name")
    void findAudienceByNameIsEmptyWhenNoneMatches() {
        server.enqueue(json("{\"total_items\":0,\"lists\":[]}"));

        assertThat(client.findAudienceByName("Nonexistent")).isEmpty();
    }

    @Test
    @DisplayName("creates an audience with the configured contact and campaign defaults")
    void createsAudience() throws InterruptedException {
        server.enqueue(json("""
                {"id":"L9","name":"CISO Prospects","stats":{"member_count":0}}"""));

        AudienceSummary created = client.createAudience("CISO Prospects");

        assertThat(created.id()).isEqualTo("L9");
        assertThat(created.name()).isEqualTo("CISO Prospects");
        RecordedRequest request = server.takeRequest();
        assertThat(request.getMethod()).isEqualTo("POST");
        assertThat(request.getPath()).isEqualTo("/3.0/lists");
        String body = request.getBody().readUtf8();
        assertThat(body)
                .contains("\"name\":\"CISO Prospects\"")
                .contains("\"company\":\"Acme Inc\"")
                .contains("\"from_email\":\"hello@acme.com\"");
    }

    @Test
    @DisplayName("refuses to create an audience when audience-defaults is not configured")
    void refusesToCreateAudienceWithoutDefaults() {
        client = buildClient(pageSize(2, 0), incompleteAudienceDefaults());

        assertThatThrownBy(() -> client.createAudience("CISO Prospects"))
                .isInstanceOf(ConfigurationException.class)
                .extracting(e -> ((ConfigurationException) e).errorCode())
                .isEqualTo(ErrorCode.CONFIGURATION_ERROR);

        // Nothing was sent to Mailchimp: the check happens before any HTTP call.
        assertThat(server.getRequestCount()).isEqualTo(0);
    }

    @Test
    @DisplayName("creates an empty draft campaign targeting the given audience")
    void createsDraftCampaign() throws InterruptedException {
        server.enqueue(json("""
                {"id":"c9","type":"regular","status":"save",
                 "settings":{"title":"August outreach"},
                 "recipients":{"list_id":"L9","list_name":"CISO Prospects"}}"""));

        CampaignSummary created = client.createDraftCampaign("L9", "August outreach");

        assertThat(created.id()).isEqualTo("c9");
        assertThat(created.title()).isEqualTo("August outreach");
        assertThat(created.status()).isEqualTo("save");
        assertThat(created.listId()).isEqualTo("L9");
        RecordedRequest request = server.takeRequest();
        assertThat(request.getMethod()).isEqualTo("POST");
        assertThat(request.getPath()).isEqualTo("/3.0/campaigns");
        assertThat(request.getBody().readUtf8())
                .contains("\"type\":\"regular\"")
                .contains("\"list_id\":\"L9\"")
                .contains("\"title\":\"August outreach\"");
    }

    @Test
    @DisplayName("404 on a missing audience during campaign creation becomes AUDIENCE_NOT_FOUND")
    void draftCampaignOnMissingAudienceIsMappedToAudienceNotFound() {
        server.enqueue(
                new MockResponse()
                        .setResponseCode(404)
                        .setHeader("Content-Type", "application/json")
                        .setBody("""
                                {"title":"Resource Not Found","status":404,
                                 "detail":"The requested resource could not be found."}"""));

        assertThatThrownBy(() -> client.createDraftCampaign("missing", "August outreach"))
                .isInstanceOf(ResourceNotFoundException.class)
                .extracting(e -> ((ResourceNotFoundException) e).errorCode())
                .isEqualTo(ErrorCode.AUDIENCE_NOT_FOUND);
    }

    private MockResponse json(String body) {
        return new MockResponse().setHeader("Content-Type", "application/json").setBody(body);
    }
}
