package com.cead.gcpterraform.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.gcpterraform.domain.GcpServiceCatalog;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ValidateGcpInfrastructureRequestUseCaseTest {

    private final GcpServiceCatalog catalog = GcpServiceCatalog.loadDefault();
    private final ValidateGcpInfrastructureRequestUseCase useCase = new ValidateGcpInfrastructureRequestUseCase(catalog);

    @Test
    void requestWithNoDetectedServicesIsIncompleteAndAsksTheUser() {
        var result = useCase.execute(new ValidateInfrastructureRequestCommand("just chatting", List.of(), Map.of()));

        assertThat(result.status()).isEqualTo(ValidationStatus.INCOMPLETE);
        assertThat(result.nextAction()).isEqualTo(NextAction.ASK_USER);
        assertThat(result.matchedServices()).isEmpty();
    }

    @Test
    void requestWithMissingRequiredFieldsIsIncomplete() {
        var result = useCase.execute(new ValidateInfrastructureRequestCommand("a bucket", List.of("storage.bucket"), Map.of()));

        assertThat(result.status()).isEqualTo(ValidationStatus.INCOMPLETE);
        assertThat(result.nextAction()).isEqualTo(NextAction.ASK_USER);
        assertThat(result.missingRequired()).extracting("id").contains("common.project_id", "common.region", "common.environment", "common.naming_prefix", "storage.bucket_name");
    }

    @Test
    void requestWithAllRequiredFieldsConfirmedAndNoOpenRecommendedIsReadyToGenerate() {
        Map<String, Object> confirmed =
                Map.of(
                        "common.project_id", "acme-prod",
                        "common.region", "us-central1",
                        "common.environment", "prod",
                        "common.naming_prefix", "acme",
                        "common.labels", Map.of(),
                        "common.owner", "platform@acme.com",
                        "storage.bucket_name", "acme-assets",
                        "storage.versioning", true);

        var result = useCase.execute(new ValidateInfrastructureRequestCommand("a bucket", List.of("storage.bucket"), confirmed));

        assertThat(result.status()).isEqualTo(ValidationStatus.READY);
        assertThat(result.nextAction()).isEqualTo(NextAction.GENERATE_TERRAFORM);
        assertThat(result.missingRequired()).isEmpty();
        assertThat(result.openRecommended()).isEmpty();
    }

    @Test
    void openRecommendedFieldsDemandAnExplicitDecisionBeforeGeneratingEvenThoughStatusIsReady() {
        Map<String, Object> confirmed =
                Map.of(
                        "common.project_id", "acme-prod",
                        "common.region", "us-central1",
                        "common.environment", "prod",
                        "common.naming_prefix", "acme",
                        "storage.bucket_name", "acme-assets");
        // common.labels/common.owner/storage.versioning deliberately left unconfirmed (RECOMMENDED).

        var result = useCase.execute(new ValidateInfrastructureRequestCommand("a bucket", List.of("storage.bucket"), confirmed));

        assertThat(result.status()).isEqualTo(ValidationStatus.READY);
        assertThat(result.nextAction()).isEqualTo(NextAction.CONFIRM_RECOMMENDED);
        assertThat(result.openRecommended()).extracting("id").contains("common.labels", "common.owner", "storage.versioning");
    }

    @Test
    void derivableFieldsAreComputedNeverAskedAndNeverAppearAsMissingOrOpen() {
        Map<String, Object> confirmed =
                Map.of(
                        "common.project_id", "acme-prod",
                        "common.region", "us-central1",
                        "common.environment", "prod",
                        "common.naming_prefix", "acme");

        var result = useCase.execute(new ValidateInfrastructureRequestCommand("a vpc", List.of("network.vpc"), confirmed));

        assertThat(result.derived()).containsEntry("network.routing_mode", "REGIONAL");
        assertThat(result.missingRequired()).extracting("id").doesNotContain("network.routing_mode");
        assertThat(result.openRecommended()).extracting("id").doesNotContain("network.routing_mode");
    }

    @Test
    void derivableFieldDependingOnAnotherUnconfirmedValueIsNotComputedYet() {
        var result = useCase.execute(new ValidateInfrastructureRequestCommand("a subnet", List.of("network.subnet"), Map.of()));

        // network.subnet_region derives from common.region, which is itself still missing.
        assertThat(result.derived()).doesNotContainKey("network.subnet_region");
    }

    @Test
    void supportedServiceIsMatched() {
        var result = useCase.execute(new ValidateInfrastructureRequestCommand("a vm", List.of("compute.instance"), Map.of()));

        assertThat(result.matchedServices()).containsExactly("compute.instance");
        assertThat(result.unsupportedServices()).isEmpty();
    }

    @Test
    void unsupportedServiceReturnsUnsupportedServiceStatusAndDoesNotBlockTheLlmGenerally() {
        var result = useCase.execute(new ValidateInfrastructureRequestCommand("a Pub/Sub topic", List.of("pubsub.topic"), Map.of()));

        assertThat(result.status()).isEqualTo(ValidationStatus.UNSUPPORTED_SERVICE);
        assertThat(result.nextAction()).isEqualTo(NextAction.CONTINUE_WITHOUT_MCP_SUPPORT);
        assertThat(result.unsupportedServices()).containsExactly("pubsub.topic");
    }

    @Test
    void mixOfSupportedAndUnsupportedServicesStillValidatesTheSupportedOnesAndFlagsTheRest() {
        var result = useCase.execute(new ValidateInfrastructureRequestCommand("a bucket and a Pub/Sub topic", List.of("storage.bucket", "pubsub.topic"), Map.of()));

        assertThat(result.matchedServices()).containsExactly("storage.bucket");
        assertThat(result.unsupportedServices()).containsExactly("pubsub.topic");
        assertThat(result.status()).isEqualTo(ValidationStatus.INCOMPLETE); // storage.bucket still has missing required fields
    }

    @Test
    void multipleServicesCombineTheCommonChecklistWithEachServicesOwnChecklist() {
        var result = useCase.execute(new ValidateInfrastructureRequestCommand("a vpc and a subnet", List.of("network.vpc", "network.subnet"), Map.of()));

        assertThat(result.missingRequired()).extracting("id")
                .contains("common.project_id", "common.region", "network.vpc_name", "network.subnet_cidr");
    }

    @Test
    void commonRequirementsAreNeverDuplicatedWhenMultipleServicesShareThem() {
        var result = useCase.execute(new ValidateInfrastructureRequestCommand("a vpc and a subnet", List.of("network.vpc", "network.subnet"), Map.of()));

        long projectIdOccurrences = result.missingRequired().stream().filter(f -> f.id().equals("common.project_id")).count();
        assertThat(projectIdOccurrences).isEqualTo(1);
    }

    @Test
    void neverInfersAValueForARequiredField() {
        // Passing every OTHER field confirmed except one REQUIRED field must still block on it -
        // proves the use case never silently fills a REQUIRED gap.
        Map<String, Object> confirmed =
                Map.of(
                        "common.region", "us-central1",
                        "common.environment", "prod",
                        "common.naming_prefix", "acme",
                        "storage.bucket_name", "acme-assets");
        // common.project_id deliberately omitted.

        var result = useCase.execute(new ValidateInfrastructureRequestCommand("a bucket", List.of("storage.bucket"), confirmed));

        assertThat(result.missingRequired()).extracting("id").containsExactly("common.project_id");
        assertThat(result.status()).isEqualTo(ValidationStatus.INCOMPLETE);
    }

    // --- V1 priority-category coverage gap fix: static IP / load balancer / DNS / monitoring ---

    @Test
    void staticIpIsRecognizedAsSupportedAndItsRequiredFieldsAreEnforced() {
        var result = useCase.execute(new ValidateInfrastructureRequestCommand("a static IP", List.of("network.static_ip"), Map.of()));

        assertThat(result.status()).isEqualTo(ValidationStatus.INCOMPLETE);
        assertThat(result.unsupportedServices()).isEmpty();
        assertThat(result.matchedServices()).containsExactly("network.static_ip");
        assertThat(result.missingRequired()).extracting("id").contains("network.static_ip_name");
    }

    @Test
    void loadBalancerIsRecognizedAsSupportedAndItsRequiredFieldsAreEnforced() {
        var result = useCase.execute(new ValidateInfrastructureRequestCommand("a load balancer", List.of("network.load_balancer"), Map.of()));

        assertThat(result.status()).isEqualTo(ValidationStatus.INCOMPLETE);
        assertThat(result.unsupportedServices()).isEmpty();
        assertThat(result.matchedServices()).containsExactly("network.load_balancer");
        assertThat(result.missingRequired()).extracting("id").contains("network.lb_name", "network.lb_protocol", "network.lb_port_range");
    }

    @Test
    void dnsIsRecognizedAsSupportedAndItsRequiredFieldsAreEnforced() {
        var result = useCase.execute(new ValidateInfrastructureRequestCommand("a DNS record", List.of("dns.managed_zone"), Map.of()));

        assertThat(result.status()).isEqualTo(ValidationStatus.INCOMPLETE);
        assertThat(result.unsupportedServices()).isEmpty();
        assertThat(result.matchedServices()).containsExactly("dns.managed_zone");
        assertThat(result.missingRequired()).extracting("id").contains("dns.zone_dns_name", "dns.record_name", "dns.record_type");
    }

    @Test
    void monitoringIsRecognizedAsSupportedAndItsRequiredFieldsAreEnforced() {
        var result =
                useCase.execute(
                        new ValidateInfrastructureRequestCommand("basic logging and an alert", List.of("monitoring.basic_observability"), Map.of()));

        assertThat(result.status()).isEqualTo(ValidationStatus.INCOMPLETE);
        assertThat(result.unsupportedServices()).isEmpty();
        assertThat(result.matchedServices()).containsExactly("monitoring.basic_observability");
        assertThat(result.missingRequired()).extracting("id")
                .contains("monitoring.log_sink_name", "monitoring.log_sink_destination", "monitoring.alert_policy_display_name");
    }

    @Test
    void theFourNewlySupportedServicesNoLongerReturnUnsupportedService() {
        for (String serviceId : List.of("network.static_ip", "network.load_balancer", "dns.managed_zone", "monitoring.basic_observability")) {
            var result = useCase.execute(new ValidateInfrastructureRequestCommand("x", List.of(serviceId), Map.of()));

            assertThat(result.status()).as(serviceId).isNotEqualTo(ValidationStatus.UNSUPPORTED_SERVICE);
            assertThat(result.unsupportedServices()).as(serviceId).isEmpty();
            assertThat(result.matchedServices()).as(serviceId).containsExactly(serviceId);
        }
    }

    @Test
    void dnsBecomesReadyToGenerateOnceEveryRequiredFieldIsConfirmedAndDerivesItsOwnFields() {
        Map<String, Object> confirmed =
                Map.of(
                        "common.project_id", "acme-prod",
                        "common.region", "us-central1",
                        "common.environment", "prod",
                        "common.naming_prefix", "acme",
                        "common.labels", Map.of(),
                        "common.owner", "platform@acme.com",
                        "dns.zone_dns_name", "example.com.",
                        "dns.record_name", "app.example.com.",
                        "dns.record_type", "A");

        var result = useCase.execute(new ValidateInfrastructureRequestCommand("a DNS record", List.of("dns.managed_zone"), confirmed));

        assertThat(result.status()).isEqualTo(ValidationStatus.READY);
        assertThat(result.nextAction()).isEqualTo(NextAction.GENERATE_TERRAFORM);
        assertThat(result.derived()).containsEntry("dns.zone_name", "acme-zone").containsEntry("dns.zone_visibility", "public");
    }

    @Test
    void combiningTwoOfTheNewServicesMergesTheCommonChecklistWithoutDuplicatesAndKeepsBothSpecificChecklists() {
        var result =
                useCase.execute(
                        new ValidateInfrastructureRequestCommand(
                                "a load balancer with a reserved IP", List.of("network.static_ip", "network.load_balancer"), Map.of()));

        assertThat(result.matchedServices()).containsExactlyInAnyOrder("network.static_ip", "network.load_balancer");
        assertThat(result.missingRequired()).extracting("id")
                .contains("common.project_id", "common.region", "network.static_ip_name", "network.lb_name");
        long commonProjectIdOccurrences = result.missingRequired().stream().filter(f -> f.id().equals("common.project_id")).count();
        assertThat(commonProjectIdOccurrences).isEqualTo(1);
    }
}
