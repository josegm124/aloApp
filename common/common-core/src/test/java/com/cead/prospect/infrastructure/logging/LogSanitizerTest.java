package com.cead.prospect.infrastructure.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The redaction rules that stand between a provider's error body and a log file on disk.
 *
 * <p>Upstream error responses routinely echo the request back, and the request carried an
 * Authorization header — so these cases are not hypothetical.
 */
class LogSanitizerTest {

    @Test
    @DisplayName("an Authorization header value is never written out")
    void masksAuthorizationHeaders() {
        String sanitised =
                LogSanitizer.sanitize(
                        "request failed: Authorization: Basic YW55c3RyaW5nOmFiYzEyMy11czIx");

        assertThat(sanitised).doesNotContain("YW55c3RyaW5nOmFiYzEyMy11czIx").contains("***");
    }

    @Test
    @DisplayName("an api_key assignment is never written out")
    void masksApiKeyAssignments() {
        String sanitised = LogSanitizer.sanitize("headers: {api_key=lusha_live_9f8e7d6c}");

        assertThat(sanitised).doesNotContain("lusha_live_9f8e7d6c");
    }

    @Test
    @DisplayName("a bearer token is never written out")
    void masksBearerTokens() {
        assertThat(LogSanitizer.sanitize("Bearer eyJhbGciOiJIUzI1NiJ9.abc.def"))
                .doesNotContain("eyJhbGciOiJIUzI1NiJ9");
    }

    @Test
    @DisplayName("email addresses are reduced, keeping the domain for diagnosis")
    void masksEmailAddresses() {
        String sanitised = LogSanitizer.sanitize("rejected contact jane.doe@acme.com");

        assertThat(sanitised).doesNotContain("jane.doe@acme.com").contains("@acme.com");
    }

    @Test
    @DisplayName("long digit runs, such as phone numbers, are masked")
    void masksPhoneNumbers() {
        assertThat(LogSanitizer.sanitize("phone 5215512345678")).doesNotContain("5215512345678");
    }

    @Test
    @DisplayName("a large body is truncated so one error cannot flood the log")
    void truncatesLongBodies() {
        String sanitised = LogSanitizer.sanitize("a".repeat(5_000));

        assertThat(sanitised).hasSizeLessThan(600).endsWith("...[truncated]");
    }

    @Test
    @DisplayName("null and blank input are handled without throwing")
    void handlesNullAndBlank() {
        assertThat(LogSanitizer.sanitize(null)).isEmpty();
        assertThat(LogSanitizer.sanitize("   ")).isEmpty();
        assertThat(LogSanitizer.maskEmail(null)).isEmpty();
    }

    @Test
    @DisplayName("maskEmail keeps just enough to recognise a contact")
    void maskEmailKeepsShape() {
        assertThat(LogSanitizer.maskEmail("jane@acme.com")).isEqualTo("j***@acme.com");
        assertThat(LogSanitizer.maskEmail("not-an-email")).isEqualTo("***");
    }

    @Test
    @DisplayName("values containing separators are quoted so key=value stays parseable")
    void quotesValuesWithSeparators() {
        assertThat(LogSanitizer.value("August newsletter")).isEqualTo("\"August newsletter\"");
        assertThat(LogSanitizer.value("simple")).isEqualTo("simple");
        assertThat(LogSanitizer.value(null)).isEmpty();
    }
}
