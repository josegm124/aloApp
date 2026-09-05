package com.cead.prospect.domain.dedup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.prospect.exception.ValidationException;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** Behaviour of the shared deduplication algorithm and of each key strategy. */
class DeduplicatorTest {

    /** Minimal record so the tests exercise the strategies, not Mailchimp or Lusha mapping. */
    private record Row(String email, String company, String domain, String phone)
            implements DeduplicableRecord {}

    private final Deduplicator deduplicator =
            new Deduplicator(
                    List.of(
                            new EmailDeduplicationStrategy(),
                            new CompanyDeduplicationStrategy(),
                            new DomainDeduplicationStrategy(),
                            new PhoneDeduplicationStrategy()));

    @Test
    @DisplayName("NONE exports every record, duplicates included")
    void noneKeepsEverything() {
        List<Row> rows =
                List.of(
                        new Row("a@x.com", "X", "x.com", null),
                        new Row("a@x.com", "X", "x.com", null));

        var result = deduplicator.deduplicate(rows, DeduplicationField.NONE);

        assertThat(result.records()).hasSize(2);
        assertThat(result.removed()).isZero();
    }

    @Test
    @DisplayName("a null field behaves like NONE rather than failing")
    void nullFieldIsTreatedAsNone() {
        List<Row> rows = List.of(new Row("a@x.com", null, null, null));

        assertThat(deduplicator.deduplicate(rows, null).records()).hasSize(1);
    }

    @Test
    @DisplayName("the first occurrence is the one kept, preserving input order")
    void firstOccurrenceWins() {
        List<Row> rows =
                List.of(
                        new Row("keep@x.com", "First", null, null),
                        new Row("other@y.com", "Second", null, null),
                        new Row("KEEP@x.com", "Third", null, null));

        var result = deduplicator.deduplicate(rows, DeduplicationField.EMAIL);

        assertThat(result.records())
                .extracting(Row::company)
                .containsExactly("First", "Second");
        assertThat(result.removed()).isEqualTo(1);
    }

    @Test
    @DisplayName("records with no value for the chosen field are kept, never discarded")
    void recordsWithoutKeyAreKept() {
        List<Row> rows =
                List.of(
                        new Row("a@x.com", "Acme", null, null),
                        new Row("b@y.com", null, null, null),
                        new Row("c@z.com", null, null, null),
                        new Row("d@w.com", "Acme", null, null));

        var result = deduplicator.deduplicate(rows, DeduplicationField.COMPANY);

        // Two Acme rows collapse to one; the two company-less rows both survive.
        assertThat(result.records()).hasSize(3);
        assertThat(result.removed()).isEqualTo(1);
        assertThat(result.recordsWithoutKey()).isEqualTo(2);
    }

    @Test
    @DisplayName("an unsupported field is refused instead of silently exporting raw data")
    void unsupportedFieldIsRejected() {
        Deduplicator emailOnly = new Deduplicator(List.of(new EmailDeduplicationStrategy()));

        assertThatThrownBy(
                        () ->
                                emailOnly.deduplicate(
                                        List.of(new Row("a@x.com", "Acme", null, null)),
                                        DeduplicationField.COMPANY))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("not supported");
    }

    @Test
    @DisplayName("counters describe the pass exactly")
    void reportsAccurateCounters() {
        List<Row> rows =
                List.of(
                        new Row("a@x.com", null, null, null),
                        new Row("a@x.com", null, null, null),
                        new Row("a@x.com", null, null, null),
                        new Row("b@x.com", null, null, null));

        var result = deduplicator.deduplicate(rows, DeduplicationField.EMAIL);

        assertThat(result.inputCount()).isEqualTo(4);
        assertThat(result.records()).hasSize(2);
        assertThat(result.removed()).isEqualTo(2);
        assertThat(result.recordsWithoutKey()).isZero();
    }

    @Nested
    @DisplayName("EMAIL")
    class Email {
        private final EmailDeduplicationStrategy strategy = new EmailDeduplicationStrategy();

        @Test
        void normalisesCaseAndWhitespace() {
            assertThat(strategy.keyOf(new Row("  Jane@Acme.COM ", null, null, null)))
                    .isEqualTo("jane@acme.com");
        }

        @Test
        void blankYieldsNoKey() {
            assertThat(strategy.keyOf(new Row("   ", null, null, null))).isNull();
            assertThat(strategy.keyOf(new Row(null, null, null, null))).isNull();
        }

        @Test
        @DisplayName("plus-tags are NOT stripped: they are not universally equivalent")
        void keepsPlusTagsDistinct() {
            assertThat(strategy.keyOf(new Row("jane+news@acme.com", null, null, null)))
                    .isNotEqualTo(strategy.keyOf(new Row("jane@acme.com", null, null, null)));
        }
    }

    @Nested
    @DisplayName("COMPANY")
    class Company {
        private final CompanyDeduplicationStrategy strategy = new CompanyDeduplicationStrategy();

        @Test
        void collapsesLegalFormsAndPunctuation() {
            String acme = strategy.keyOf(new Row(null, "Acme, Inc.", null, null));
            assertThat(acme).isEqualTo("acme");
            assertThat(strategy.keyOf(new Row(null, "ACME  Incorporated", null, null)))
                    .isEqualTo(acme);
            assertThat(strategy.keyOf(new Row(null, "acme", null, null))).isEqualTo(acme);
        }

        @Test
        @DisplayName("a name that is only a legal form is not reduced to nothing")
        void doesNotEraseSingleTokenNames() {
            assertThat(strategy.keyOf(new Row(null, "Ltd", null, null))).isEqualTo("ltd");
        }

        @Test
        void keepsDistinctCompaniesApart() {
            assertThat(strategy.keyOf(new Row(null, "Acme Systems", null, null)))
                    .isNotEqualTo(strategy.keyOf(new Row(null, "Acme Foods", null, null)));
        }
    }

    @Nested
    @DisplayName("DOMAIN")
    class Domain {
        private final DomainDeduplicationStrategy strategy = new DomainDeduplicationStrategy();

        @Test
        void normalisesSchemeWwwAndPath() {
            assertThat(strategy.keyOf(new Row(null, null, "https://www.Acme.com/about", null)))
                    .isEqualTo("acme.com");
            assertThat(strategy.keyOf(new Row(null, null, "acme.com.", null))).isEqualTo("acme.com");
        }
    }

    @Nested
    @DisplayName("PHONE")
    class Phone {
        private final PhoneDeduplicationStrategy strategy = new PhoneDeduplicationStrategy();

        @Test
        void ignoresFormatting() {
            assertThat(strategy.keyOf(new Row(null, null, null, "+52 (55) 1234-5678")))
                    .isEqualTo("525512345678");
        }

        @Test
        @DisplayName("a too-short number yields no key rather than merging strangers")
        void rejectsShortNumbers() {
            assertThat(strategy.keyOf(new Row(null, null, null, "1234"))).isNull();
        }
    }
}
