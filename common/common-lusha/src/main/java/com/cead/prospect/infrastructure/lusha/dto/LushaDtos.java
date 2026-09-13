package com.cead.prospect.infrastructure.lusha.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;

/**
 * Wire-format types for the Lusha API v3.
 *
 * <p>Names match the official OpenAPI description (Lusha uses camelCase, so no naming strategy is
 * needed). Nothing here is guessed.
 *
 * <p>Request types are annotated {@code @JsonInclude(NON_NULL)} for a reason that matters
 * commercially, not just cosmetically: a filter object serialised with null members is not the same
 * request as one without it, and sending filters the caller never asked for would change which — and
 * how many — results Lusha bills us for.
 */
public final class LushaDtos {

    private LushaDtos() {}

    // ----------------------------------------------------------------- requests

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ProspectingRequest(
            Pagination pagination, Filters filters, Options options) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Pagination(Integer page, Integer size) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Filters(ContactFilters contacts, CompanyFilters companies) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ContactFilters(ContactCriteria include, ContactCriteria exclude) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CompanyFilters(CompanyCriteria include, CompanyCriteria exclude) {}

    /** Contact-level filters. Seniority is keyed by numeric id, not by name. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ContactCriteria(
            List<String> jobTitles,
            List<String> departments,
            List<Integer> seniorityIds,
            List<String> countries,
            List<String> existingDataPoints) {}

    /** Company-level filters. Industry lives here, not on the contact. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CompanyCriteria(
            List<String> names,
            List<String> domains,
            List<String> industriesLabels,
            List<Range> sizes) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Range(Integer min, Integer max) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Options(Boolean includePartialProfiles, Integer maxContactsPerCompany) {}

    /**
     * Enrichment request. {@code reveal} is the billing dial: each named field is charged per
     * contact.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record EnrichRequest(List<String> ids, List<String> reveal, Boolean waterfallEnabled) {}

    // ---------------------------------------------------------------- responses

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProspectingResponse(
            String requestId,
            List<ContactPreview> results,
            PaginationResponse pagination,
            Billing billing,
            /* Lusha can report a failure in-band with HTTP 200; see LushaHttpClient. */
            Integer statusCode,
            String message) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PaginationResponse(Integer page, Integer size, Integer total) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Billing(Integer creditsCharged, Integer resultsReturned) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ContactPreview(
            String id,
            String firstName,
            String lastName,
            String fullName,
            JobTitle jobTitle,
            Company company,
            Location location,
            SocialLinks socialLinks,
            /** Data points Lusha holds for this contact, e.g. ["emails","phones"]. */
            List<String> has,
            /** What can be unlocked and what each would cost. */
            List<CanReveal> canReveal,
            ItemError error) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CanReveal(String field, Integer credits) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record JobTitle(String title, List<String> departments, String seniority) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Company(String id, String name, String domain, String industry) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Location(
            String country, String countryIso2, String state, String city, String continent) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SocialLinks(String linkedin, String xUrl) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record EnrichResponse(
            String requestId,
            List<EnrichedContact> results,
            Billing billing,
            Integer statusCode,
            String message) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record EnrichedContact(
            String id,
            String firstName,
            String lastName,
            String fullName,
            JobTitle jobTitle,
            Location location,
            List<EmailAddress> emails,
            List<PhoneNumber> phones,
            Company company,
            SocialLinks socialLinks,
            String updateDate,
            ItemError error) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record EmailAddress(
            String email, String type, String confidence, String updateDate) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PhoneNumber(
            String number, String type, Boolean doNotCall, String updateDate) {}

    /** Per-item failure. Lusha reports these inside a 200 response, one entry at a time. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ItemError(String code, String message) {}

    /** Lusha's error body: {@code {"statusCode": 400, "message": "..."}}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ErrorResponse(Integer statusCode, String message) {}

    /**
     * Filter discovery. The spec types {@code values} loosely because its shape varies by filter
     * type, so it is parsed generically and normalised by the response mapper.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FilterValuesResponse(List<Object> values) {}

    // ----------------------------------------------------------- account usage (F005)

    /**
     * Account usage response. Field names match what the live Lusha account actually returned
     * during F005 discovery (2026-09-13) - not the conflicting candidate paths/shapes from
     * documentation alone. {@code pricing} is intentionally loosely typed per action (see
     * {@link PricingEntry}) since the set of billable actions is provider-defined and may grow.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AccountUsageResponse(
            Credits credits,
            RateLimits rateLimits,
            Plan plan,
            Map<String, PricingEntry> pricing,
            Integer statusCode,
            String message) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Credits(Long total, Long used, Long remaining) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RateLimits(RateLimitWindow daily, RateLimitWindow hourly, RateLimitWindow minute) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RateLimitWindow(Long limit, Long used, Long remaining, String resetsAt) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Plan(String category, String renewalType, String startDate, String endDate) {}

    /** One billable action's pricing, e.g. {@code revealEmail -> {credits:1, perQuantity:1, ...}}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PricingEntry(Integer credits, Integer perQuantity, List<String> tools) {}
}
