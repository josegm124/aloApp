package com.cead.gcpterraform.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class GcpServiceCatalogTest {

    @Test
    void loadsTheShippedV1CatalogWithAllExpectedServices() {
        GcpServiceCatalog catalog = GcpServiceCatalog.loadDefault();

        assertThat(catalog.catalogVersion()).isEqualTo("v1");
        assertThat(catalog.commonRequirements()).isNotEmpty();
        assertThat(catalog.isSupported("network.vpc")).isTrue();
        assertThat(catalog.isSupported("storage.bucket")).isTrue();
        assertThat(catalog.isSupported("compute.instance")).isTrue();
        assertThat(catalog.isSupported("sql.instance")).isTrue();
        assertThat(catalog.isSupported("iam.service_account")).isTrue();
        assertThat(catalog.isSupported("network.static_ip")).isTrue();
        assertThat(catalog.isSupported("network.load_balancer")).isTrue();
        assertThat(catalog.isSupported("dns.managed_zone")).isTrue();
        assertThat(catalog.isSupported("monitoring.basic_observability")).isTrue();
        assertThat(catalog.isSupported("not.a.real.service")).isFalse();
    }

    @Test
    void everyServiceHasAtLeastOneRequirementAndOneTerraformResourceType() {
        GcpServiceCatalog catalog = GcpServiceCatalog.loadDefault();

        for (GcpServiceDefinition service : catalog.allServices()) {
            assertThat(service.requirements()).as(service.id() + " requirements").isNotEmpty();
            assertThat(service.terraformResourceTypes()).as(service.id() + " terraformResourceTypes").isNotEmpty();
        }
    }

    /**
     * Closes the V1 spec-coverage gap found on review: static/external IP reservation, DNS, load
     * balancing, and logging/monitoring were explicitly named priority categories in the spec's own
     * "Alcance V1" section but had no catalog entry - confirmed absent (no service, no field) before
     * this test/catalog addition. Terraform resource type names are the real Google provider
     * resource types (google_compute_address, google_dns_managed_zone/record_set,
     * google_compute_forwarding_rule/backend_service/health_check,
     * google_logging_project_sink/google_monitoring_alert_policy) - not invented.
     */
    @Test
    void coversThePreviouslyMissingV1PriorityCategories() {
        GcpServiceCatalog catalog = GcpServiceCatalog.loadDefault();

        assertThat(catalog.findService("network.static_ip").orElseThrow().category()).isEqualTo("networking");
        assertThat(catalog.findService("network.static_ip").orElseThrow().terraformResourceTypes()).containsExactly("google_compute_address");

        assertThat(catalog.findService("network.load_balancer").orElseThrow().category()).isEqualTo("networking");
        assertThat(catalog.findService("network.load_balancer").orElseThrow().terraformResourceTypes())
                .contains("google_compute_forwarding_rule", "google_compute_backend_service", "google_compute_health_check");

        assertThat(catalog.findService("dns.managed_zone").orElseThrow().category()).isEqualTo("dns");
        assertThat(catalog.findService("dns.managed_zone").orElseThrow().terraformResourceTypes())
                .contains("google_dns_managed_zone", "google_dns_record_set");

        assertThat(catalog.findService("monitoring.basic_observability").orElseThrow().category()).isEqualTo("monitoring");
        assertThat(catalog.findService("monitoring.basic_observability").orElseThrow().terraformResourceTypes())
                .contains("google_logging_project_sink", "google_monitoring_alert_policy");
    }

}
