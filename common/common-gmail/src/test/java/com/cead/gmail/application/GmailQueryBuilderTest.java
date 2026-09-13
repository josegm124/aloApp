package com.cead.gmail.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class GmailQueryBuilderTest {

    private final GmailQueryBuilder builder = new GmailQueryBuilder(Clock.fixed(Instant.parse("2026-09-13T00:00:00Z"), ZoneOffset.UTC));

    @Test
    void emptyFiltersProduceAnEmptyQuery() {
        assertThat(builder.build(null, null, null, null, null, null, null)).isEmpty();
    }

    @Test
    void unreadTrueAddsIsUnread() {
        assertThat(builder.build(null, null, true, null, null, null, null)).isEqualTo("is:unread");
    }

    @Test
    void unreadFalseAddsIsRead() {
        assertThat(builder.build(null, null, false, null, null, null, null)).isEqualTo("is:read");
    }

    @Test
    void senderRecipientSubjectAreQuotedAndOperatorPrefixed() {
        assertThat(builder.build(null, null, null, "a@example.com", "b@example.com", "hello world", null))
                .isEqualTo("from:\"a@example.com\" to:\"b@example.com\" subject:\"hello world\"");
    }

    @Test
    void keywordsAreQuotedWithoutAnOperator() {
        assertThat(builder.build(null, null, null, null, null, null, "invoice")).isEqualTo("\"invoice\"");
    }

    @Test
    void dateRangeProducesAfterAndBeforeClauses() {
        String query = builder.build("2026-01-01", "2026-01-31", null, null, null, null, null);
        assertThat(query).contains("after:").contains("before:");
    }

    @Test
    void fromDateAfterToDateIsRejected() {
        assertThatThrownBy(() -> builder.build("2026-02-01", "2026-01-01", null, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void malformedDateIsRejected() {
        assertThatThrownBy(() -> builder.build("not-a-date", null, null, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aQuoteInAFilterValueIsEscaped() {
        assertThat(builder.build(null, null, null, null, null, "say \"hi\"", null)).isEqualTo("subject:\"say \\\"hi\\\"\"");
    }

    @Test
    void blankKeywordsAreSilentlyIgnoredNotRejected() {
        assertThat(builder.build(null, null, null, null, null, null, "   ")).isEmpty();
    }

    @Test
    void keywordsThatAreOnlyControlCharactersAreRejected() {
        assertThatThrownBy(() -> builder.build(null, null, null, null, null, null, ""))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
