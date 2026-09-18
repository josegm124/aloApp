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

}
