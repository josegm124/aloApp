package com.meetingknowledge.retrieval.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SystemControllerTest {

    @Test
    void healthReportsUpWithApplicationName() {
        var response = new SystemController("secret").health();

        assertThat(response).containsEntry("status", "UP").containsEntry("application", "knowledge-retrieval-service");
        assertThat(response).containsKey("timestamp");
    }

    @Test
    void configurationReportsConfiguredWhenPasswordPresent() {
        var response = new SystemController("secret").configuration();

        assertThat(response).containsEntry("allConfigured", true).containsEntry("opensearchPasswordConfigured", true);
    }

    @Test
    void configurationReportsNotConfiguredWhenPasswordBlank() {
        var response = new SystemController("").configuration();

        assertThat(response).containsEntry("allConfigured", false).containsEntry("opensearchPasswordConfigured", false);
    }
}
