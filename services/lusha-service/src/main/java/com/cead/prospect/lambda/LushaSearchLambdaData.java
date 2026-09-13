package com.cead.prospect.lambda;

import com.cead.prospect.domain.model.lusha.Prospect;
import com.cead.prospect.domain.model.lusha.ProspectSearchResult;
import com.cead.prospect.domain.model.lusha.RevealField;
import java.util.List;
import java.util.Map;

/**
 * Preview-only contact data - never PII Lusha has not revealed (every field here comes from
 * {@link Prospect}'s pre-reveal state, where email/phone are structurally null). {@code canReveal}
 * is the exact per-field cost basis the caller must resend to {@code quoteContactReveal}/
 * {@code revealContacts} - aloApp keeps no server-side memory of this search.
 */
public record LushaSearchLambdaData(String requestId, int count, Integer totalAvailable, List<ContactPreview> contacts) {

    public record CanRevealEntry(String field, int credits) {}

    public record ContactPreview(
            String contactId,
            String firstName,
            String lastName,
            String fullName,
            String jobTitle,
            List<String> departments,
            String seniority,
            String companyId,
            String companyName,
            String companyDomain,
            String companyIndustry,
            String country,
            String state,
            String city,
            String linkedinUrl,
            List<String> availableDataPoints,
            List<CanRevealEntry> canReveal) {}

    public static LushaSearchLambdaData from(ProspectSearchResult result) {
        List<ContactPreview> contacts =
                result.prospects().stream()
                        .map(p -> toPreview(p, result.canRevealByContactId().get(p.lushaContactId())))
                        .toList();
        return new LushaSearchLambdaData(result.requestId(), contacts.size(), result.totalAvailable(), contacts);
    }

    private static ContactPreview toPreview(Prospect p, Map<RevealField, Integer> canReveal) {
        List<CanRevealEntry> entries =
                canReveal == null
                        ? List.of()
                        : canReveal.entrySet().stream().map(e -> new CanRevealEntry(e.getKey().name(), e.getValue())).toList();
        return new ContactPreview(
                p.lushaContactId(), p.firstName(), p.lastName(), p.fullName(), p.jobTitle(), p.departments(),
                p.seniority(), p.companyId(), p.companyName(), p.companyDomain(), p.companyIndustry(), p.country(),
                p.state(), p.city(), p.linkedinUrl(), p.availableDataPoints(), entries);
    }
}
