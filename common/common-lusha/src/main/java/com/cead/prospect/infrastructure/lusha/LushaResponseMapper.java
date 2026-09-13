package com.cead.prospect.infrastructure.lusha;

import com.cead.prospect.application.port.LushaClient;
import com.cead.prospect.domain.model.lusha.CreditScope;
import com.cead.prospect.domain.model.lusha.Prospect;
import com.cead.prospect.domain.model.lusha.ProviderCreditUsage;
import com.cead.prospect.domain.model.lusha.RevealField;
import com.cead.prospect.infrastructure.lusha.dto.LushaDtos;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Translates Lusha wire types into this application's model. */
@Component
public class LushaResponseMapper {

    /** A search preview: identity and firmographics only, never personal contact details. */
    public Prospect toProspect(LushaDtos.ContactPreview dto) {
        LushaDtos.JobTitle job = dto.jobTitle();
        LushaDtos.Company company = dto.company();
        LushaDtos.Location location = dto.location();

        return new Prospect(
                dto.id(),
                dto.firstName(),
                dto.lastName(),
                fullName(dto.fullName(), dto.firstName(), dto.lastName()),
                job == null ? null : job.title(),
                job == null ? List.of() : orEmpty(job.departments()),
                job == null ? null : job.seniority(),
                company == null ? null : company.id(),
                company == null ? null : company.name(),
                company == null ? null : company.domain(),
                company == null ? null : company.industry(),
                location == null ? null : location.country(),
                location == null ? null : location.state(),
                location == null ? null : location.city(),
                dto.socialLinks() == null ? null : dto.socialLinks().linkedin(),
                null, null, null, List.of(),   // no email before enrichment
                null, null, null, List.of(),   // no phone before enrichment
                false,
                orEmpty(dto.has()),
                totalRevealCredits(dto.canReveal()),
                dto.error() == null ? null : dto.error().code(),
                dto.error() == null ? null : dto.error().message());
    }

    /** An enriched record: the paid result, with contact details filled in. */
    public Prospect toProspect(LushaDtos.EnrichedContact dto) {
        LushaDtos.JobTitle job = dto.jobTitle();
        LushaDtos.Company company = dto.company();
        LushaDtos.Location location = dto.location();

        List<LushaDtos.EmailAddress> emails = orEmpty(dto.emails());
        List<LushaDtos.PhoneNumber> phones = orEmpty(dto.phones());

        // Lusha can return several addresses; the first is the primary and the rest are kept in a
        // separate column rather than being dropped.
        LushaDtos.EmailAddress primaryEmail = emails.isEmpty() ? null : emails.get(0);
        LushaDtos.PhoneNumber primaryPhone = phones.isEmpty() ? null : phones.get(0);

        return new Prospect(
                dto.id(),
                dto.firstName(),
                dto.lastName(),
                fullName(dto.fullName(), dto.firstName(), dto.lastName()),
                job == null ? null : job.title(),
                job == null ? List.of() : orEmpty(job.departments()),
                job == null ? null : job.seniority(),
                company == null ? null : company.id(),
                company == null ? null : company.name(),
                company == null ? null : company.domain(),
                company == null ? null : company.industry(),
                location == null ? null : location.country(),
                location == null ? null : location.state(),
                location == null ? null : location.city(),
                dto.socialLinks() == null ? null : dto.socialLinks().linkedin(),
                primaryEmail == null ? null : primaryEmail.email(),
                primaryEmail == null ? null : primaryEmail.type(),
                primaryEmail == null ? null : primaryEmail.confidence(),
                emails.stream().skip(1).map(LushaDtos.EmailAddress::email).toList(),
                primaryPhone == null ? null : primaryPhone.number(),
                primaryPhone == null ? null : primaryPhone.type(),
                primaryPhone == null ? null : primaryPhone.doNotCall(),
                phones.stream().skip(1).map(LushaDtos.PhoneNumber::number).toList(),
                true,
                List.of(),
                0,
                dto.error() == null ? null : dto.error().code(),
                dto.error() == null ? null : dto.error().message());
    }

    /**
     * Normalises the loosely-typed filter-values payload.
     *
     * <p>Lusha's own specification declares this field as "shape depends on filter type", so the
     * mapper accepts both a list of plain strings and a list of objects, and probes the usual key
     * names rather than assuming one. Guessing a single shape here would produce a confusing
     * validation failure later, at the point where credits are about to be spent.
     */
    public List<LushaClient.FilterValue> toFilterValues(LushaDtos.FilterValuesResponse response) {
        if (response == null || response.values() == null) {
            return List.of();
        }
        List<LushaClient.FilterValue> values = new ArrayList<>();
        for (Object raw : response.values()) {
            if (raw instanceof String label) {
                values.add(new LushaClient.FilterValue(label, null));
            } else if (raw instanceof Map<?, ?> map) {
                String label = firstString(map, "name", "label", "value", "text", "title");
                Integer id = firstInteger(map, "id", "value", "code");
                if (label != null) {
                    values.add(new LushaClient.FilterValue(label, id));
                }
            }
        }
        return List.copyOf(values);
    }

    private String firstString(Map<?, ?> map, String... keys) {
        for (String key : keys) {
            Object value = map.get(key);
            if (value instanceof String s && !s.isBlank()) {
                return s;
            }
        }
        return null;
    }

    private Integer firstInteger(Map<?, ?> map, String... keys) {
        for (String key : keys) {
            Object value = map.get(key);
            if (value instanceof Number n) {
                return n.intValue();
            }
            if (value instanceof String s) {
                try {
                    return Integer.valueOf(s.strip());
                } catch (NumberFormatException ignored) {
                    // Not a numeric id; keep looking.
                }
            }
        }
        return null;
    }

    /** Sum of what unlocking every available field would cost for one contact. */
    private int totalRevealCredits(List<LushaDtos.CanReveal> canReveal) {
        if (canReveal == null) {
            return 0;
        }
        return canReveal.stream()
                .mapToInt(item -> item.credits() == null ? 0 : item.credits())
                .sum();
    }

    /**
     * Per-contact, per-field reveal cost exactly as Lusha's {@code canReveal} reported it - the raw
     * basis F005's SaaS quote/reveal capabilities need (see {@link
     * com.cead.prospect.domain.model.lusha.ProspectSearchResult#canRevealByContactId()}).
     * {@code canReveal} entries whose {@code field} does not match a known {@link RevealField} (only
     * {@code EMAILS}/{@code PHONES} are modelled - aloApp's V1 reveal scope) are skipped, not
     * guessed at.
     */
    public Map<String, Map<RevealField, Integer>> toCanRevealByContactId(List<LushaDtos.ContactPreview> results) {
        if (results == null) {
            return Map.of();
        }
        Map<String, Map<RevealField, Integer>> byContactId = new HashMap<>();
        for (LushaDtos.ContactPreview preview : results) {
            if (preview.id() == null || preview.canReveal() == null) {
                continue;
            }
            Map<RevealField, Integer> byField = new EnumMap<>(RevealField.class);
            for (LushaDtos.CanReveal entry : preview.canReveal()) {
                revealFieldOf(entry.field()).ifPresent(field -> byField.put(field, entry.credits() == null ? 0 : entry.credits()));
            }
            if (!byField.isEmpty()) {
                byContactId.put(preview.id(), byField);
            }
        }
        return byContactId;
    }

    private Optional<RevealField> revealFieldOf(String wireValue) {
        if (wireValue == null) {
            return Optional.empty();
        }
        for (RevealField field : RevealField.values()) {
            if (field.wireValue().equalsIgnoreCase(wireValue.strip())) {
                return Optional.of(field);
            }
        }
        return Optional.empty();
    }

    /** Live provider-credit snapshot. {@code creditScope} is never invented - see F005 planning §13.2. */
    public ProviderCreditUsage toProviderCreditUsage(LushaDtos.AccountUsageResponse dto) {
        if (dto == null || dto.credits() == null) {
            return new ProviderCreditUsage(null, null, 0L, CreditScope.UNKNOWN, Instant.now());
        }
        long available = dto.credits().remaining() == null ? 0L : dto.credits().remaining();
        return new ProviderCreditUsage(
                dto.credits().total(), dto.credits().used(), available, CreditScope.UNKNOWN, Instant.now());
    }

    private String fullName(String fullName, String first, String last) {
        if (fullName != null && !fullName.isBlank()) {
            return fullName;
        }
        String joined = ((first == null ? "" : first) + " " + (last == null ? "" : last)).strip();
        return joined.isEmpty() ? null : joined;
    }

    private <T> List<T> orEmpty(List<T> values) {
        return values == null ? List.of() : values;
    }
}
