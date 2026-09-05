package com.cead.prospect.infrastructure.mailchimp;

import com.cead.prospect.application.port.MailchimpClient;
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
import com.cead.prospect.infrastructure.http.ProviderErrorTranslator;
import com.cead.prospect.infrastructure.http.RetryExecutor;
import com.cead.prospect.infrastructure.http.RetrySpec;
import com.cead.prospect.infrastructure.mailchimp.dto.MailchimpDtos;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Mailchimp Marketing API v3 adapter.
 *
 * <p>Owns everything transport-related: HTTP Basic authentication, the data-centre host, offset
 * pagination, timeouts, retry decisions and error translation. Callers see only the port.
 *
 * <p>Two behaviours are worth calling out:
 *
 * <ul>
 *   <li><b>Pagination is bounded.</b> Every paged read stops at {@code app.mailchimp.max-pages}. A
 *       provider bug that always returns a full page must not turn into an infinite loop.
 *   <li><b>Reads and the member upsert are both retried, and that is safe.</b> The reads are GETs,
 *       and {@code PUT /lists/{id}/members/{hash}} is idempotent by construction: the subscriber
 *       hash is derived from the address, so repeating the call converges on the same single
 *       contact instead of creating duplicates. Mailchimp charges nothing per call, so no credit
 *       risk applies here — unlike Lusha, where enrichment is never retried.
 * </ul>
 */
@Component
public class MailchimpHttpClient implements MailchimpClient {

    private static final Logger log = LoggerFactory.getLogger(MailchimpHttpClient.class);
    private static final String PROVIDER = "MAILCHIMP";

    private final RestClient restClient;
    private final MailchimpProperties properties;
    private final MailchimpCredentialsResolver credentialsResolver;
    private final MailchimpResponseMapper mapper;
    private final ProviderErrorTranslator errorTranslator;
    private final RetryExecutor retryExecutor;
    private final MailchimpAudienceDefaultsProperties audienceDefaults;

    public MailchimpHttpClient(
            @Qualifier(MailchimpHttpClientConfig.MAILCHIMP_CLIENT) RestClient restClient,
            MailchimpProperties properties,
            MailchimpCredentialsResolver credentialsResolver,
            MailchimpResponseMapper mapper,
            ProviderErrorTranslator errorTranslator,
            RetryExecutor retryExecutor,
            MailchimpAudienceDefaultsProperties audienceDefaults) {
        this.restClient = restClient;
        this.properties = properties;
        this.credentialsResolver = credentialsResolver;
        this.mapper = mapper;
        this.errorTranslator = errorTranslator;
        this.retryExecutor = retryExecutor;
        this.audienceDefaults = audienceDefaults;
    }

    @Override
    public List<CampaignSummary> listCampaigns(CampaignQuery query) {
        MailchimpCredentials credentials = credentialsResolver.resolve();
        List<CampaignSummary> collected = new ArrayList<>();
        int pageSize = properties.pageSize();

        for (int page = 0; page < properties.maxPages(); page++) {
            int offset = page * pageSize;
            UriComponentsBuilder uri =
                    UriComponentsBuilder.fromUriString(credentials.baseUrl() + "/campaigns")
                            .queryParam("count", pageSize)
                            .queryParam("offset", offset)
                            .queryParam("sort_field", "send_time")
                            .queryParam("sort_dir", "DESC")
                            // Ask only for what is exported: smaller payloads, faster paging.
                            .queryParam(
                                    "fields",
                                    "total_items,campaigns.id,campaigns.web_id,campaigns.type,"
                                        + "campaigns.create_time,campaigns.archive_url,"
                                        + "campaigns.status,campaigns.emails_sent,"
                                        + "campaigns.send_time,campaigns.settings.subject_line,"
                                        + "campaigns.settings.preview_text,campaigns.settings.title,"
                                        + "campaigns.recipients.list_id,"
                                        + "campaigns.recipients.list_name,"
                                        + "campaigns.recipients.recipient_count");

            if (query.status() != null && !query.status().isBlank()) {
                uri.queryParam("status", query.status());
            }
            if (query.sinceSendTime() != null) {
                uri.queryParam(
                        "since_send_time",
                        query.sinceSendTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
            }
            if (query.beforeSendTime() != null) {
                uri.queryParam(
                        "before_send_time",
                        query.beforeSendTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
            }

            MailchimpDtos.CampaignListResponse response =
                    get(
                            credentials,
                            uri.build(true).toUri(),
                            MailchimpDtos.CampaignListResponse.class,
                            "listCampaigns",
                            ErrorCode.CAMPAIGN_NOT_FOUND);

            List<MailchimpDtos.Campaign> campaigns =
                    response == null || response.campaigns() == null
                            ? List.of()
                            : response.campaigns();

            campaigns.stream().map(mapper::toCampaignSummary).forEach(collected::add);

            if (query.maxCampaigns() != null && collected.size() >= query.maxCampaigns()) {
                return collected.subList(0, query.maxCampaigns());
            }
            // A short page means we have reached the end.
            if (campaigns.size() < pageSize) {
                break;
            }
        }
        collected.sort(mapper.newestFirst());
        return collected;
    }

    @Override
    public CampaignStatistics fetchReport(String campaignId) {
        MailchimpCredentials credentials = credentialsResolver.resolve();
        URI uri =
                UriComponentsBuilder.fromUriString(credentials.baseUrl() + "/reports/{id}")
                        .buildAndExpand(campaignId)
                        .encode()
                        .toUri();

        MailchimpDtos.Report report =
                get(
                        credentials,
                        uri,
                        MailchimpDtos.Report.class,
                        "fetchReport",
                        ErrorCode.CAMPAIGN_NOT_FOUND);

        if (report == null) {
            throw new ExternalApiException(
                    ErrorCode.EXTERNAL_API_ERROR,
                    PROVIDER,
                    200,
                    "Mailchimp returned an empty report for this campaign.",
                    "null body for campaignId=" + campaignId);
        }
        return mapper.toCampaignStatistics(report);
    }

    @Override
    public List<RecipientActivity> fetchRecipientActivity(String campaignId, String campaignTitle) {
        MailchimpCredentials credentials = credentialsResolver.resolve();
        List<RecipientActivity> collected = new ArrayList<>();
        int pageSize = properties.pageSize();

        for (int page = 0; page < properties.maxPages(); page++) {
            URI uri =
                    UriComponentsBuilder.fromUriString(
                                    credentials.baseUrl() + "/reports/{id}/email-activity")
                            .queryParam("count", pageSize)
                            .queryParam("offset", page * pageSize)
                            .buildAndExpand(campaignId)
                            .encode()
                            .toUri();

            MailchimpDtos.EmailActivityResponse response =
                    get(
                            credentials,
                            uri,
                            MailchimpDtos.EmailActivityResponse.class,
                            "fetchRecipientActivity",
                            ErrorCode.CAMPAIGN_NOT_FOUND);

            List<MailchimpDtos.EmailActivity> emails =
                    response == null || response.emails() == null ? List.of() : response.emails();

            emails.stream()
                    .map(dto -> mapper.toRecipientActivity(dto, campaignId, campaignTitle))
                    .forEach(collected::add);

            if (emails.size() < pageSize) {
                break;
            }
        }
        return collected;
    }

    @Override
    public List<AudienceSummary> listAudiences() {
        MailchimpCredentials credentials = credentialsResolver.resolve();
        URI uri =
                UriComponentsBuilder.fromUriString(credentials.baseUrl() + "/lists")
                        .queryParam("count", Math.min(properties.pageSize(), 1000))
                        .queryParam("fields", "total_items,lists.id,lists.name,lists.stats.member_count")
                        .build(true)
                        .toUri();

        MailchimpDtos.AudienceListResponse response =
                get(
                        credentials,
                        uri,
                        MailchimpDtos.AudienceListResponse.class,
                        "listAudiences",
                        ErrorCode.AUDIENCE_NOT_FOUND);

        if (response == null || response.lists() == null) {
            return List.of();
        }
        return response.lists().stream().map(mapper::toAudienceSummary).toList();
    }

    @Override
    public Optional<AudienceSummary> findAudienceByName(String name) {
        return listAudiences().stream()
                .filter(a -> a.name() != null && a.name().equalsIgnoreCase(name))
                .findFirst();
    }

    @Override
    public AudienceSummary createAudience(String name) {
        if (!audienceDefaults.isComplete()) {
            throw new ConfigurationException(
                    ("Cannot create a new Mailchimp audience named '%s': app.mailchimp.audience-defaults"
                                    + " is not fully configured. Set contact (company, address1,"
                                    + " city, state, zip, country), permissionReminder and"
                                    + " campaignDefaults (fromName, fromEmail, subject) in"
                                    + " application.yml, or import into an existing audience by its"
                                    + " exact name instead.")
                            .formatted(name),
                    "audience-defaults incomplete; requested new audience name=" + name);
        }

        MailchimpCredentials credentials = credentialsResolver.resolve();
        URI uri = UriComponentsBuilder.fromUriString(credentials.baseUrl() + "/lists").build(true).toUri();

        MailchimpAudienceDefaultsProperties.Contact contact = audienceDefaults.contact();
        MailchimpAudienceDefaultsProperties.CampaignDefaults campaignDefaults =
                audienceDefaults.campaignDefaults();

        MailchimpDtos.AudienceCreateRequest body =
                new MailchimpDtos.AudienceCreateRequest(
                        name,
                        new MailchimpDtos.Contact(
                                contact.company(),
                                contact.address1(),
                                contact.city(),
                                contact.state(),
                                contact.zip(),
                                contact.country()),
                        audienceDefaults.permissionReminder(),
                        audienceDefaults.emailTypeOption(),
                        new MailchimpDtos.CampaignDefaults(
                                campaignDefaults.fromName(),
                                campaignDefaults.fromEmail(),
                                campaignDefaults.subject(),
                                campaignDefaults.language()));

        // Not retried: a repeated call after a transient failure could create two audiences with
        // the same name, unlike the idempotent member upsert or a side-effect-free GET.
        MailchimpDtos.Audience response =
                call(
                        () ->
                                restClient
                                        .post()
                                        .uri(uri)
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                credentialsResolver.basicAuthHeader(credentials))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .body(body)
                                        .retrieve()
                                        .onStatus(
                                                HttpStatusCode::isError,
                                                (req, res) -> {
                                                    throw errorTranslator.translate(
                                                            res,
                                                            PROVIDER,
                                                            "createAudience",
                                                            ErrorCode.EXTERNAL_API_ERROR);
                                                })
                                        .body(MailchimpDtos.Audience.class),
                        "createAudience");

        if (response == null) {
            throw new ExternalApiException(
                    ErrorCode.EXTERNAL_API_ERROR,
                    PROVIDER,
                    200,
                    "Mailchimp returned an empty response after creating the audience.",
                    "null body creating audience name=" + name);
        }
        return mapper.toAudienceSummary(response);
    }

    @Override
    public CampaignSummary createDraftCampaign(String listId, String campaignName) {
        MailchimpCredentials credentials = credentialsResolver.resolve();
        URI uri =
                UriComponentsBuilder.fromUriString(credentials.baseUrl() + "/campaigns")
                        .build(true)
                        .toUri();

        MailchimpDtos.CampaignCreateRequest body =
                new MailchimpDtos.CampaignCreateRequest(
                        "regular",
                        new MailchimpDtos.CampaignCreateRecipients(listId),
                        new MailchimpDtos.CampaignCreateSettings(campaignName));

        // Not retried, for the same reason as createAudience: a repeated call after a transient
        // failure could create two draft campaigns instead of one.
        MailchimpDtos.Campaign response =
                call(
                        () ->
                                restClient
                                        .post()
                                        .uri(uri)
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                credentialsResolver.basicAuthHeader(credentials))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .body(body)
                                        .retrieve()
                                        .onStatus(
                                                HttpStatusCode::isError,
                                                (req, res) -> {
                                                    throw errorTranslator.translate(
                                                            res,
                                                            PROVIDER,
                                                            "createDraftCampaign",
                                                            ErrorCode.AUDIENCE_NOT_FOUND);
                                                })
                                        .body(MailchimpDtos.Campaign.class),
                        "createDraftCampaign");

        if (response == null) {
            throw new ExternalApiException(
                    ErrorCode.EXTERNAL_API_ERROR,
                    PROVIDER,
                    200,
                    "Mailchimp returned an empty response after creating the campaign.",
                    "null body creating campaign listId=" + listId + " name=" + campaignName);
        }
        return mapper.toCampaignSummary(response);
    }

    @Override
    public List<com.cead.prospect.domain.model.mailchimp.MailchimpMemberProfile> listMembers(
            String listId) {
        MailchimpCredentials credentials = credentialsResolver.resolve();
        List<com.cead.prospect.domain.model.mailchimp.MailchimpMemberProfile> collected =
                new ArrayList<>();
        int pageSize = properties.pageSize();

        for (int page = 0; page < properties.maxPages(); page++) {
            URI uri =
                    UriComponentsBuilder.fromUriString(credentials.baseUrl() + "/lists/{listId}/members")
                            .queryParam("count", pageSize)
                            .queryParam("offset", page * pageSize)
                            .queryParam("fields", "total_items,members.email_address,members.merge_fields")
                            .buildAndExpand(listId)
                            .encode()
                            .toUri();

            MailchimpDtos.MemberListResponse response =
                    get(
                            credentials,
                            uri,
                            MailchimpDtos.MemberListResponse.class,
                            "listMembers",
                            ErrorCode.AUDIENCE_NOT_FOUND);

            List<MailchimpDtos.Member> members =
                    response == null || response.members() == null ? List.of() : response.members();

            members.stream().map(dto -> mapper.toMemberProfile(dto, listId)).forEach(collected::add);

            if (members.size() < pageSize) {
                break;
            }
        }
        return collected;
    }

    /**
     * Mailchimp's classic Automations API ({@code GET /automations}) still exists but returns an
     * empty list for any account whose workflows were built in the newer Customer Journey builder —
     * verified empirically against a real account with active workflows. Customer Journeys is where
     * those workflows actually live, so that is what {@link #listAutomations} and
     * {@link #listAutomationEmails} target; {@code workflow_id} in this application's port means a
     * journey id.
     */
    @Override
    public List<AutomationWorkflowSummary> listAutomations() {
        MailchimpCredentials credentials = credentialsResolver.resolve();
        // No offset loop: verified this endpoint ignores `count`/offset paging entirely and always
        // returns every journey in one response.
        URI uri =
                UriComponentsBuilder.fromUriString(credentials.baseUrl() + "/customer-journeys/journeys")
                        .build(true)
                        .toUri();

        MailchimpDtos.CustomerJourneyListResponse response =
                get(
                        credentials,
                        uri,
                        MailchimpDtos.CustomerJourneyListResponse.class,
                        "listAutomations",
                        ErrorCode.AUTOMATION_NOT_FOUND);

        if (response == null || response.journeys() == null) {
            return List.of();
        }
        return response.journeys().stream().map(mapper::toAutomationWorkflowSummary).toList();
    }

    @Override
    public List<AutomationEmailSummary> listAutomationEmails(String workflowId) {
        MailchimpCredentials credentials = credentialsResolver.resolve();
        // Same as listAutomations: this endpoint returns every step of the journey in one response,
        // and a journey's step count is small in practice, so no offset loop is needed.
        URI uri =
                UriComponentsBuilder.fromUriString(
                                credentials.baseUrl() + "/customer-journeys/journeys/{workflowId}/steps")
                        .buildAndExpand(workflowId)
                        .encode()
                        .toUri();

        MailchimpDtos.JourneyStepListResponse response =
                get(
                        credentials,
                        uri,
                        MailchimpDtos.JourneyStepListResponse.class,
                        "listAutomationEmails",
                        ErrorCode.AUTOMATION_NOT_FOUND);

        if (response == null || response.steps() == null) {
            return List.of();
        }
        // Most steps are triggers/delays/conditions, not emails; toAutomationEmailSummary returns
        // null for those, which this filters out rather than exposing a list of nulls.
        return response.steps().stream()
                .map(step -> mapper.toAutomationEmailSummary(step, workflowId))
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    @Override
    public MemberUpsertOutcome upsertMember(String listId, MemberUpsert member) {
        MailchimpCredentials credentials = credentialsResolver.resolve();
        String hash = subscriberHash(member.email());

        URI uri =
                UriComponentsBuilder.fromUriString(
                                credentials.baseUrl() + "/lists/{listId}/members/{hash}")
                        .buildAndExpand(listId, hash)
                        .encode()
                        .toUri();

        MailchimpDtos.MemberUpsertRequest body =
                new MailchimpDtos.MemberUpsertRequest(
                        member.email(),
                        member.status(),
                        mergeFields(member),
                        member.tags().isEmpty() ? null : member.tags());

        try {
            MailchimpDtos.MemberResponse response =
                    retryExecutor.execute(
                            "upsertMember",
                            RetrySpec.of(properties.maxRetries(), properties.retryInitialBackoff()),
                            () ->
                                    call(
                                            () ->
                                                    restClient
                                                            .put()
                                                            .uri(uri)
                                                            .header(
                                                                    HttpHeaders.AUTHORIZATION,
                                                                    credentialsResolver
                                                                            .basicAuthHeader(
                                                                                    credentials))
                                                            .contentType(MediaType.APPLICATION_JSON)
                                                            .body(body)
                                                            .retrieve()
                                                            .onStatus(
                                                                    HttpStatusCode::isError,
                                                                    (req, res) -> {
                                                                        throw errorTranslator
                                                                                .translate(
                                                                                        res,
                                                                                        PROVIDER,
                                                                                        "upsertMember",
                                                                                        ErrorCode
                                                                                                .AUDIENCE_NOT_FOUND);
                                                                    })
                                                            .body(MailchimpDtos.MemberResponse.class),
                                            "upsertMember"));

            // Mailchimp does not say whether it created or updated, so the response status is used:
            // a contact it already knew keeps its own status, a new one gets status_if_new.
            boolean createdWithRequestedStatus =
                    response != null && member.status().equalsIgnoreCase(response.status());
            return new MemberUpsertOutcome(
                    member.email(),
                    createdWithRequestedStatus
                            ? MemberUpsertOutcome.ImportStatus.CREATED
                            : MemberUpsertOutcome.ImportStatus.UPDATED,
                    response == null ? null : "mailchimpStatus=" + response.status());

        } catch (ExternalApiException e) {
            // A 400 is this contact's problem (bad address, compliance state), not the batch's.
            // Anything else — auth, throttling, outage — would fail identically for every remaining
            // contact, so it propagates and stops the import.
            if (e.httpStatus() != null && e.httpStatus() == 400) {
                log.warn(
                        "member rejected listId={} emailMasked={} detail={}",
                        listId,
                        com.cead.prospect.infrastructure.logging.LogSanitizer.maskEmail(
                                member.email()),
                        e.technicalDetail());
                return new MemberUpsertOutcome(
                        member.email(),
                        MemberUpsertOutcome.ImportStatus.FAILED,
                        "Mailchimp rejected this contact (HTTP 400).");
            }
            throw e;
        }
    }

    /**
     * Mailchimp identifies a member by the MD5 of the lower-cased address. This is a lookup key
     * defined by their API, not a security primitive.
     */
    static String subscriberHash(String email) {
        try {
            MessageDigest md5 = MessageDigest.getInstance("MD5");
            byte[] digest =
                    md5.digest(email.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(32);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 is required by every JVM but is unavailable", e);
        }
    }

    /** Only non-empty merge fields are sent; empty ones would blank existing Mailchimp data. */
    private Map<String, Object> mergeFields(MemberUpsert member) {
        Map<String, Object> fields = new LinkedHashMap<>();
        putIfPresent(fields, "FNAME", member.firstName());
        putIfPresent(fields, "LNAME", member.lastName());
        putIfPresent(fields, "COMPANY", member.company());
        putIfPresent(fields, "TITLE", member.jobTitle());
        putIfPresent(fields, "PHONE", member.phone());
        return fields.isEmpty() ? null : fields;
    }

    private void putIfPresent(Map<String, Object> target, String key, String value) {
        if (value != null && !value.isBlank()) {
            target.put(key, value);
        }
    }

    private <T> T get(
            MailchimpCredentials credentials,
            URI uri,
            Class<T> type,
            String operation,
            ErrorCode notFoundCode) {

        return retryExecutor.execute(
                operation,
                RetrySpec.of(properties.maxRetries(), properties.retryInitialBackoff()),
                () ->
                        call(
                                () ->
                                        restClient
                                                .get()
                                                .uri(uri)
                                                .header(
                                                        HttpHeaders.AUTHORIZATION,
                                                        credentialsResolver.basicAuthHeader(
                                                                credentials))
                                                .accept(MediaType.APPLICATION_JSON)
                                                .retrieve()
                                                .onStatus(
                                                        HttpStatusCode::isError,
                                                        (req, res) -> {
                                                            throw errorTranslator.translate(
                                                                    res,
                                                                    PROVIDER,
                                                                    operation,
                                                                    notFoundCode);
                                                        })
                                                .body(type),
                                operation));
    }

    /** Converts transport failures into the retryable form; status failures already are. */
    private <T> T call(Supplier<T> request, String operation) {
        try {
            return request.get();
        } catch (ResourceAccessException e) {
            throw errorTranslator.transportFailure(PROVIDER, operation, e);
        }
    }
}
