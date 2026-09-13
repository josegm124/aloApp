package com.cead.gmail.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class GmailIntegrationIdTest {

    @Test
    void sameAddressWithDifferentCasingProducesTheSameIntegrationId() {
        assertThat(GmailIntegrationId.forEmail("A@Example.com")).isEqualTo(GmailIntegrationId.forEmail("a@example.com"));
        assertThat(GmailIntegrationId.forEmail("  a@example.com  ")).isEqualTo(GmailIntegrationId.forEmail("a@example.com"));
    }

    @Test
    void integrationIdIsProviderPrefixed() {
        assertThat(GmailIntegrationId.forEmail("a@example.com")).isEqualTo("GMAIL#a@example.com");
    }

    @Test
    void blankEmailIsRejected() {
        assertThatThrownBy(() -> GmailIntegrationId.forEmail("  ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GmailIntegrationId.forEmail(null)).isInstanceOf(IllegalArgumentException.class);
    }
}
