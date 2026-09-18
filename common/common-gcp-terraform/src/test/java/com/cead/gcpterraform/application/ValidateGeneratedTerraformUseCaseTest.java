package com.cead.gcpterraform.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.gcpterraform.domain.GcpServiceCatalog;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ValidateGeneratedTerraformUseCaseTest {

    private final GcpServiceCatalog catalog = GcpServiceCatalog.loadDefault();
    private final ValidateGeneratedTerraformUseCase useCase = new ValidateGeneratedTerraformUseCase(catalog);

    private static final String VALID_BUCKET_TF =
            """
            resource "google_storage_bucket" "assets" {
              name     = "acme-assets"
              project  = "acme-prod"
              location = "us-central1"
            }
            """;

    @Test
    void validTerraformMatchingConfirmedRequirementsPasses() {
        var command =
                new ValidateTerraformCommand(
                        Map.of("bucket.tf", VALID_BUCKET_TF),
                        List.of("storage.bucket"),
                        Map.of(
                                "common.project_id", "acme-prod",
                                "common.region", "us-central1",
                                "common.environment", "prod",
                                "common.naming_prefix", "acme",
                                "storage.bucket_name", "acme-assets"));

        var result = useCase.execute(command);

        assertThat(result.status()).isEqualTo(TerraformValidationStatus.VALID);
        assertThat(result.canDeliverToUser()).isTrue();
        assertThat(result.errors()).isEmpty();
    }

    @Test
    void terraformMissingTheExpectedResourceBlockForAMatchedServiceIsInvalid() {
        var command =
                new ValidateTerraformCommand(
                        Map.of("empty.tf", "# nothing here\n"),
                        List.of("storage.bucket"),
                        Map.of("storage.bucket_name", "acme-assets"));

        var result = useCase.execute(command);

        assertThat(result.status()).isEqualTo(TerraformValidationStatus.INVALID);
        assertThat(result.canDeliverToUser()).isFalse();
        assertThat(result.errors()).anyMatch(e -> e.contains("google_storage_bucket"));
    }

    @Test
    void terraformGeneratedBeforeARequiredFieldWasEverConfirmedIsInvalidRegardlessOfFileContent() {
        // Simulates a contradiction: the LLM generated Terraform, but storage.bucket_name was
        // never actually confirmed in confirmedValues - must not trust the file alone.
        var command =
                new ValidateTerraformCommand(Map.of("bucket.tf", VALID_BUCKET_TF), List.of("storage.bucket"), Map.of("common.project_id", "acme-prod"));

        var result = useCase.execute(command);

        assertThat(result.status()).isEqualTo(TerraformValidationStatus.INVALID);
        assertThat(result.errors()).anyMatch(e -> e.contains("storage.bucket_name"));
    }

    @Test
    void incompleteOrTruncatedTerraformWithUnbalancedBracesIsInvalid() {
        var command =
                new ValidateTerraformCommand(
                        Map.of("broken.tf", "resource \"google_storage_bucket\" \"assets\" {\n  name = \"acme-assets\"\n"),
                        List.of("storage.bucket"),
                        Map.of("storage.bucket_name", "acme-assets"));

        var result = useCase.execute(command);

        assertThat(result.status()).isEqualTo(TerraformValidationStatus.INVALID);
        assertThat(result.errors()).anyMatch(e -> e.contains("Unbalanced braces"));
    }

    @Test
    void noFilesSubmittedIsInvalid() {
        var result = useCase.execute(new ValidateTerraformCommand(Map.of(), List.of("storage.bucket"), Map.of()));

        assertThat(result.status()).isEqualTo(TerraformValidationStatus.INVALID);
        assertThat(result.canDeliverToUser()).isFalse();
    }

    @Test
    void claimingAnUnsupportedServiceAsMatchedIsInvalid() {
        var command = new ValidateTerraformCommand(Map.of("x.tf", "resource \"google_pubsub_topic\" \"x\" {}\n"), List.of("pubsub.topic"), Map.of());

        var result = useCase.execute(command);

        assertThat(result.status()).isEqualTo(TerraformValidationStatus.INVALID);
        assertThat(result.errors()).anyMatch(e -> e.contains("not in catalog"));
    }
}
