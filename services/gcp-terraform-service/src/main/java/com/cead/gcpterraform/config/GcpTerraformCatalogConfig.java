package com.cead.gcpterraform.config;

import com.cead.gcpterraform.domain.GcpServiceCatalog;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * {@link GcpServiceCatalog} has a private constructor and a static {@code loadDefault()} factory
 * (see that class), so it cannot be discovered by component scanning like the {@code @Service}
 * use cases - this is the one bean-wiring seam the service layer owns for this product.
 */
@Configuration
public class GcpTerraformCatalogConfig {

    @Bean
    public GcpServiceCatalog gcpServiceCatalog() {
        return GcpServiceCatalog.loadDefault();
    }
}
