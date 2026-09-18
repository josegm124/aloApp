package com.cead.gcpterraform.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * V1 catalog of supported GCP services, loaded once from the classpath resource
 * {@code gcp-services-catalog.json} - not the whole of GCP (the spec's own explicit "no intentar
 * cubrir el 100%" instruction), an editable/extensible starting set covering every category the
 * spec names (networking, storage, compute, database, IAM). See this module's README for exactly
 * how to add a new service.
 */
public final class GcpServiceCatalog {

    private final String catalogVersion;
    private final List<RequirementField> commonRequirements;
    private final Map<String, GcpServiceDefinition> servicesById;

    private GcpServiceCatalog(String catalogVersion, List<RequirementField> commonRequirements, List<GcpServiceDefinition> services) {
        this.catalogVersion = catalogVersion;
        this.commonRequirements = List.copyOf(commonRequirements);
        Map<String, GcpServiceDefinition> byId = new LinkedHashMap<>();
        for (GcpServiceDefinition service : services) {
            byId.put(service.id(), service);
        }
        this.servicesById = Map.copyOf(byId);
    }

    /** Loads the shipped V1 catalog from the classpath. Fails fast (not a silent empty catalog) if the resource is missing or malformed. */
    public static GcpServiceCatalog loadDefault() {
        return loadFrom("/gcp-services-catalog.json");
    }

    /** Package-visible for tests that need a different/smaller fixture catalog. */
    static GcpServiceCatalog loadFrom(String classpathResource) {
        try (InputStream in = GcpServiceCatalog.class.getResourceAsStream(classpathResource)) {
            if (in == null) {
                throw new IllegalStateException("GCP services catalog resource not found: " + classpathResource);
            }
            ObjectMapper mapper = new ObjectMapper();
            CatalogDocument doc = mapper.readValue(in, CatalogDocument.class);
            return new GcpServiceCatalog(doc.catalogVersion, doc.commonRequirements, doc.services);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to load GCP services catalog from " + classpathResource, e);
        }
    }

    public String catalogVersion() {
        return catalogVersion;
    }

    public List<RequirementField> commonRequirements() {
        return commonRequirements;
    }

    public List<GcpServiceDefinition> allServices() {
        return List.copyOf(servicesById.values());
    }

    public Optional<GcpServiceDefinition> findService(String serviceId) {
        return Optional.ofNullable(servicesById.get(serviceId));
    }

    public boolean isSupported(String serviceId) {
        return servicesById.containsKey(serviceId);
    }

    /** Jackson deserialization target only - not exposed outside this class. */
    private static final class CatalogDocument {
        public String catalogVersion;
        public List<RequirementField> commonRequirements;
        public List<GcpServiceDefinition> services;
    }
}
