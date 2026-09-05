package com.cead.prospect.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cead.prospect.application.port.MailchimpClient;
import com.cead.prospect.application.port.MailchimpSecretName;
import com.cead.prospect.application.port.SecretProvider;
import com.cead.prospect.support.FakeSecretProvider;
import com.cead.prospect.support.StubMailchimpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Boots the real mailchimp-service application context and drives the HTTP layer.
 *
 * <p>Mailchimp is replaced by a stub and the Keychain by an in-memory fake, so this test can never
 * reach api.mailchimp.com. The scheduler is disabled for the same reason: a context refresh must
 * not trigger a real export.
 *
 * <p>The contacts-file import endpoint ({@code POST /api/v1/mailchimp/imports/from-file}) is not
 * exercised end-to-end here — its file-parsing behaviour is already covered by
 * {@code ContactsWorkbookImportReaderTest} and its orchestration by
 * {@code ImportContactsFromFileUseCaseTest} in {@code common-mailchimp}. This test only confirms
 * it is wired into the running application (via the OpenAPI document check below).
 */
@SpringBootTest(
        properties = {
            "app.scheduler.mailchimp.enabled=false",
            "app.mailchimp.include-recipient-activity=false"
        })
@AutoConfigureMockMvc
@Import(MailchimpServiceIntegrationTest.StubProviders.class)
class MailchimpServiceIntegrationTest {

    @TempDir static Path exportRoot;

    @DynamicPropertySource
    static void exportDirectory(DynamicPropertyRegistry registry) {
        registry.add("app.export.base-directory", () -> exportRoot.toString());
        registry.add("app.logging.directory", () -> exportRoot.resolve("logs").toString());
    }

    @TestConfiguration
    static class StubProviders {

        @Bean
        @Primary
        SecretProvider secretProvider() {
            return new FakeSecretProvider()
                    .with(MailchimpSecretName.MAILCHIMP_API_KEY, "test-key-us21")
                    .with(MailchimpSecretName.MAILCHIMP_SERVER_PREFIX, "us21");
        }

        @Bean
        @Primary
        MailchimpClient mailchimpClient() {
            return new StubMailchimpClient()
                    .withSentCampaign("c1", "August newsletter")
                    .withSentCampaign("c2", "September newsletter")
                    .withAudience("L1", "Main audience", 42)
                    .withAutomation("w1", "TXOne", "sending")
                    .withAutomationEmail("w1", "e1", "TXONE 2", "Welcome to TXOne");
        }
    }

    @Autowired private MockMvc mockMvc;

    @Test
    @DisplayName("the health endpoint responds without touching Mailchimp")
    void healthEndpoint() throws Exception {
        mockMvc.perform(get("/api/v1/system/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    @DisplayName("the configuration endpoint reports readiness without returning any secret")
    void configurationEndpointNeverLeaksValues() throws Exception {
        String body =
                mockMvc.perform(get("/api/v1/system/configuration"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.allConfigured").value(true))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        assertThat(body).doesNotContain("test-key-us21");
    }

    @Test
    @DisplayName("an all-campaigns export writes one file per campaign and returns a manifest")
    void exportAllCampaigns() throws Exception {
        String body =
                mockMvc.perform(
                                post("/api/v1/mailchimp/exports/campaigns")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"deduplicateBy\":\"NONE\"}"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.status").value("SUCCESS"))
                        .andExpect(jsonPath("$.campaignsProcessed").value(2))
                        .andExpect(jsonPath("$.filesGenerated").value(2))
                        .andExpect(jsonPath("$.executionId").isNotEmpty())
                        .andExpect(jsonPath("$.files[0].fileName").isNotEmpty())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        String path = com.jayway.jsonpath.JsonPath.read(body, "$.files[0].filePath");
        assertThat(Files.exists(Path.of(path))).isTrue();
    }

    @Test
    @DisplayName("a single-campaign export returns one flat result, not a manifest")
    void exportSingleCampaign() throws Exception {
        mockMvc.perform(
                        post("/api/v1/mailchimp/exports/campaigns/c1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.campaignId").value("c1"))
                .andExpect(jsonPath("$.status").value("SUCCESS"));
    }

    @Test
    @DisplayName("an unknown campaign returns 404 with CAMPAIGN_NOT_FOUND and no stack trace")
    void unknownCampaignReturnsStructuredError() throws Exception {
        String body =
                mockMvc.perform(
                                post("/api/v1/mailchimp/exports/campaigns/does-not-exist")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{}"))
                        .andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.code").value("CAMPAIGN_NOT_FOUND"))
                        .andExpect(jsonPath("$.retryGuidance").value("DO_NOT_RETRY"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        assertThat(body).doesNotContain("Exception").doesNotContain("at com.cead");
    }

    @Test
    @DisplayName("an invalid enum value is rejected as a validation error, not a 500")
    void invalidEnumIsValidationError() throws Exception {
        mockMvc.perform(
                        post("/api/v1/mailchimp/exports/campaigns")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"deduplicateBy\":\"NOT_A_FIELD\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("automation workflows are listed with their id and name")
    void listAutomations() throws Exception {
        mockMvc.perform(get("/api/v1/mailchimp/automations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].workflowId").value("w1"))
                .andExpect(jsonPath("$[0].name").value("TXOne"));
    }

    @Test
    @DisplayName("an automation email export reuses the exact same schema as a campaign export")
    void exportAutomationEmail() throws Exception {
        mockMvc.perform(
                        post("/api/v1/mailchimp/exports/automations/w1/emails/e1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.campaignId").value("e1"))
                .andExpect(jsonPath("$.status").value("SUCCESS"));
    }

    @Test
    @DisplayName("the OpenAPI document is generated and describes every operation, including imports")
    void openApiDocumentIsGenerated() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.paths['/api/v1/mailchimp/exports/campaigns'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/system/configuration'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/mailchimp/automations'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/mailchimp/imports/from-file'].post").exists())
                // The old combined-workflow path must NOT exist on this service.
                .andExpect(jsonPath("$.paths['/api/v1/workflows/lusha-to-mailchimp']").doesNotExist());
    }
}
