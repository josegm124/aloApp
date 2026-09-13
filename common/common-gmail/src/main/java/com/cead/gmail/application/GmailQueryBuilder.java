package com.cead.gmail.application;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Builds a Gmail search-query string from structured filters - a Java port of the reference
 * behavior in {@code mcp/email-mcp}'s {@code GmailQueryBuilder}, adapted to {@code java.time}.
 */
@Component
public class GmailQueryBuilder {

    private static final Pattern CONTROL_CHARACTERS = Pattern.compile("[\\x00-\\x1f\\x7f]+");

    private final ZoneId zone;

    public GmailQueryBuilder(Clock clock) {
        this.zone = clock.getZone();
    }

    public String build(
            String fromDate, String toDate, Boolean unread, String sender, String recipient, String subject, String keywords) {
        LocalDate startDate = parseDate(fromDate, "fromDate");
        LocalDate endDate = parseDate(toDate, "toDate");
        if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
            throw new IllegalArgumentException("fromDate must not be after toDate.");
        }

        List<String> clauses = new ArrayList<>();
        if (startDate != null) {
            ZonedDateTime start = startDate.atStartOfDay(zone);
            // Gmail's after: operator is strict; subtract one second to include midnight itself.
            clauses.add("after:" + (start.toEpochSecond() - 1));
        }
        if (endDate != null) {
            ZonedDateTime exclusiveEnd = endDate.plusDays(1).atStartOfDay(zone);
            clauses.add("before:" + exclusiveEnd.toEpochSecond());
        }

        if (Boolean.TRUE.equals(unread)) {
            clauses.add("is:unread");
        } else if (Boolean.FALSE.equals(unread)) {
            clauses.add("is:read");
        }

        appendField(clauses, "from", sender);
        appendField(clauses, "to", recipient);
        appendField(clauses, "subject", subject);
        if (keywords != null && !keywords.isBlank()) {
            clauses.add(quoted(keywords));
        }

        return String.join(" ", clauses);
    }

    private static LocalDate parseDate(String value, String fieldName) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(fieldName + " must be formatted YYYY-MM-DD: " + value, e);
        }
    }

    private static void appendField(List<String> clauses, String operator, String value) {
        if (value != null && !value.isBlank()) {
            clauses.add(operator + ":" + quoted(value));
        }
    }

    private static String quoted(String value) {
        String sanitized = CONTROL_CHARACTERS.matcher(value).replaceAll(" ").trim();
        if (sanitized.isEmpty()) {
            throw new IllegalArgumentException("Text filters must not be only whitespace or control characters.");
        }
        String escaped = sanitized.replace("\\", "\\\\").replace("\"", "\\\"");
        return "\"" + escaped + "\"";
    }
}
