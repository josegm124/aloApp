package com.cead.creativedirection.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CreativeCatalogTest {

    @Test
    void loadsTheShippedV1CatalogWithAllThreeSectors() {
        CreativeCatalog catalog = CreativeCatalog.loadDefault();

        assertThat(catalog.catalogVersion()).isEqualTo("v1");
        assertThat(catalog.findSector(Sector.CYBERSECURITY)).isPresent();
        assertThat(catalog.findSector(Sector.HEALTH)).isPresent();
        assertThat(catalog.findSector(Sector.ART_CULTURE)).isPresent();
    }

    @Test
    void everySectorHasAFullyPopulatedPrincipleSet() {
        CreativeCatalog catalog = CreativeCatalog.loadDefault();

        for (Sector sector : Sector.values()) {
            CreativeSectorPrinciples principles = catalog.findSector(sector).orElseThrow();
            assertThat(principles.primaryPalette()).as(sector + " primaryPalette").isNotEmpty();
            assertThat(principles.secondaryPalette()).as(sector + " secondaryPalette").isNotEmpty();
            assertThat(principles.accentOptions()).as(sector + " accentOptions").isNotEmpty();
            assertThat(principles.typographyDirections()).as(sector + " typographyDirections").isNotEmpty();
            assertThat(principles.composition()).as(sector + " composition").isNotEmpty();
            assertThat(principles.visualDensity()).as(sector + " visualDensity").isNotBlank();
            assertThat(principles.backgroundTreatment()).as(sector + " backgroundTreatment").isNotEmpty();
            assertThat(principles.imageDirection()).as(sector + " imageDirection").isNotEmpty();
            assertThat(principles.tone()).as(sector + " tone").isNotEmpty();
            assertThat(principles.spacing()).as(sector + " spacing").isNotEmpty();
            assertThat(principles.contrast()).as(sector + " contrast").isNotEmpty();
            assertThat(principles.hardRules()).as(sector + " hardRules").isNotEmpty();
            assertThat(principles.softRecommendations()).as(sector + " softRecommendations").isNotEmpty();
        }
    }

    @Test
    void noSectorCatalogEntryNamesARealBrandOrCompany() {
        // Cheap regression guard for the product spec's own "no copiar marcas especificas" rule -
        // not exhaustive brand detection, just a tripwire against the most obvious mistake.
        CreativeCatalog catalog = CreativeCatalog.loadDefault();

        for (Sector sector : Sector.values()) {
            CreativeSectorPrinciples principles = catalog.findSector(sector).orElseThrow();
            String all =
                    String.join(
                            " ",
                            String.join(" ", principles.primaryPalette()),
                            String.join(" ", principles.secondaryPalette()),
                            String.join(" ", principles.hardRules()),
                            String.join(" ", principles.softRecommendations()));
            assertThat(all.toLowerCase()).doesNotContain("apple").doesNotContain("nike").doesNotContain("google");
        }
    }
}
