package com.cead.gcpterraform.lambda;

import com.cead.gcpterraform.domain.GcpServiceCatalog;
import com.cead.gcpterraform.domain.GcpServiceDefinition;
import com.cead.gcpterraform.domain.RequirementField;
import java.util.List;

/** Response payload for {@code get_supported_gcp_services} - the full V1 catalog, as-is. */
record GcpServicesCatalogLambdaData(String catalogVersion, List<RequirementField> commonRequirements, List<GcpServiceDefinition> services) {

    static GcpServicesCatalogLambdaData from(GcpServiceCatalog catalog) {
        return new GcpServicesCatalogLambdaData(catalog.catalogVersion(), catalog.commonRequirements(), catalog.allServices());
    }
}
