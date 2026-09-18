package com.cead.creativedirection.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * V1 catalog of abstract, per-sector design principles, loaded once from the classpath resource
 * {@code creative-sectors-catalog.json} - mirrors {@code common-gcp-terraform}'s
 * {@code GcpServiceCatalog} loading convention exactly. See this module's README for the exact
 * steps to add a new sector.
 */
public final class CreativeCatalog {

    private final String catalogVersion;
    private final Map<Sector, CreativeSectorPrinciples> sectorsByKey;

    private CreativeCatalog(String catalogVersion, List<CreativeSectorPrinciples> sectors) {
        this.catalogVersion = catalogVersion;
        Map<Sector, CreativeSectorPrinciples> byKey = new LinkedHashMap<>();
        for (CreativeSectorPrinciples sector : sectors) {
            byKey.put(sector.sector(), sector);
        }
        this.sectorsByKey = Map.copyOf(byKey);
    }

    /** Loads the shipped V1 catalog from the classpath. Fails fast (not a silent empty catalog) if the resource is missing or malformed. */
    public static CreativeCatalog loadDefault() {
        return loadFrom("/creative-sectors-catalog.json");
    }

    /** Package-visible for tests that need a different/smaller fixture catalog. */
    static CreativeCatalog loadFrom(String classpathResource) {
        try (InputStream in = CreativeCatalog.class.getResourceAsStream(classpathResource)) {
            if (in == null) {
                throw new IllegalStateException("Creative direction catalog resource not found: " + classpathResource);
            }
            ObjectMapper mapper = new ObjectMapper();
            CatalogDocument doc = mapper.readValue(in, CatalogDocument.class);
            return new CreativeCatalog(doc.catalogVersion, doc.sectors);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to load creative direction catalog from " + classpathResource, e);
        }
    }

    public String catalogVersion() {
        return catalogVersion;
    }

    public Optional<CreativeSectorPrinciples> findSector(Sector sector) {
        return Optional.ofNullable(sectorsByKey.get(sector));
    }

    /** Jackson deserialization target only - not exposed outside this class. */
    private static final class CatalogDocument {
        public String catalogVersion;
        public List<CreativeSectorPrinciples> sectors;
    }
}
