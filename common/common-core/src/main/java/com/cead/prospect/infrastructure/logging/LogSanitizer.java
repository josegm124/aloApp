package com.cead.prospect.infrastructure.logging;

import java.util.regex.Pattern;

/**
 * Last line of defence against putting sensitive data in a log file.
 *
 * <p>Callers are expected not to log secrets in the first place; this class exists so that the few
 * places that must log provider-supplied text (error bodies, for instance) cannot leak a
 * credential, a full email address or a full phone number by accident.
 */
public final class LogSanitizer {

    private static final Pattern EMAIL =
            Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern LONG_DIGITS = Pattern.compile("\\d{7,}");
    private static final Pattern BEARER = Pattern.compile("(?i)(bearer|basic)\\s+[A-Za-z0-9._~+/=-]+");
    private static final Pattern API_KEY_ASSIGNMENT =
            Pattern.compile("(?i)(api[_-]?key|apikey|authorization|password|token|secret)\\s*[:=]\\s*\\S+");

    private static final int MAX_LENGTH = 500;

    private LogSanitizer() {}

    /** Masks credentials and personal data, then truncates. Null-safe. */
    public static String sanitize(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        // Order matters. The scheme pattern must run first: "Authorization: Basic <token>" would
        // otherwise be consumed by the assignment pattern, which only swallows the word "Basic" and
        // would leave the token itself in the log.
        String masked = BEARER.matcher(raw).replaceAll("$1 ***");
        masked = API_KEY_ASSIGNMENT.matcher(masked).replaceAll("$1=***");
        masked = EMAIL.matcher(masked).replaceAll(LogSanitizer::maskEmailMatch);
        masked = LONG_DIGITS.matcher(masked).replaceAll("***");
        masked = masked.replaceAll("\\s+", " ").trim();
        return masked.length() > MAX_LENGTH ? masked.substring(0, MAX_LENGTH) + "...[truncated]" : masked;
    }

    /**
     * Reduces an email to a shape that is still useful for diagnosis but is not the address itself,
     * e.g. {@code jane.doe@example.com} becomes {@code j***@example.com}.
     */
    public static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return "";
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }

    private static String maskEmailMatch(java.util.regex.MatchResult m) {
        return maskEmail(m.group());
    }

    /** Wraps a value for key=value output, quoting it when it contains separators. */
    public static String value(Object raw) {
        if (raw == null) {
            return "";
        }
        String s = String.valueOf(raw);
        return s.indexOf(' ') >= 0 || s.indexOf('=') >= 0 ? "\"" + s.replace("\"", "'") + "\"" : s;
    }
}
