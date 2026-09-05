package com.cead.prospect.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cead.prospect.application.port.LushaClient;
import com.cead.prospect.application.port.LushaSecretName;
import com.cead.prospect.application.port.SecretProvider;
import com.cead.prospect.support.FakeSecretProvider;
import com.cead.prospect.support.StubLushaClient;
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
 * Boots the real lusha-service application context and drives the HTTP layer.
 *
 * <p>Lusha is replaced by a stub and the Keychain by an in-memory fake, so this test can never
 * reach api.lusha.com and never consumes a real credit.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(LushaServiceIntegrationTest.StubProviders.class)
class LushaServiceIntegrationTest {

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
            return new FakeSecretProvider().with(LushaSecretName.LUSHA_API_KEY, "test-lusha-key");
        }

        @Bean
        @Primary
        LushaClient lushaClient() {
            return new StubLushaClient()
                    .withSearchCredits(2)
                    .withEnrichCredits(3)
                    .withPreview("1", "Acme", 1, "emails")
                    .withPreview("2", "Globex", 1, "emails");
        }
    }

    @Autowired private MockMvc mockMvc;

    @Test
    @DisplayName("the health endpoint responds without touching Lusha")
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

        assertThat(body).doesNotContain("test-lusha-key");
    }

    @Test
    @DisplayName("a search with no filters is refused with 400 and no credits spent")
    void searchWithoutFiltersIsRefused() throws Exception {
        mockMvc.perform(
                        post("/api/v1/lusha/prospects/export")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("a search-only export spends no reveal credits")
    void searchOnlyExport() throws Exception {
        mockMvc.perform(
                        post("/api/v1/lusha/prospects/export")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"jobTitles\":[\"CTO\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.prospectsExported").value(2))
                .andExpect(jsonPath("$.revealCreditsCharged").value(0))
                .andExpect(jsonPath("$.sample[0].email").doesNotExist());
    }

    @Test
    @DisplayName("a reveal over budget returns 402 LUSHA_CREDIT_RISK")
    void overBudgetReturns402() throws Exception {
        mockMvc.perform(
                        post("/api/v1/lusha/prospects/export")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"jobTitles\":[\"CTO\"],\"reveal\":[\"EMAILS\"],"
                                                + "\"maxRevealCredits\":0}"))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.code").value("LUSHA_CREDIT_RISK"))
                .andExpect(jsonPath("$.retryGuidance").value("DO_NOT_RETRY"));
    }

    @Test
    @DisplayName("the OpenAPI document is generated and never exposes a Mailchimp endpoint")
    void openApiDocumentIsGenerated() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.paths['/api/v1/lusha/prospects/export'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/system/configuration'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/mailchimp/imports/from-file']").doesNotExist())
                .andExpect(
                        jsonPath("$.paths['/api/v1/workflows/lusha-to-mailchimp']").doesNotExist());
    }
}
