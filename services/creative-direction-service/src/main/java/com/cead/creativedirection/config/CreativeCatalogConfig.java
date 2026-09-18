package com.cead.creativedirection.config;

import com.cead.creativedirection.domain.CreativeCatalog;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * {@link CreativeCatalog} has a private constructor and a static {@code loadDefault()} factory, so
 * it cannot be discovered by component scanning like the {@code @Service} use case - mirrors
 * {@code gcp-terraform-service}'s {@code GcpTerraformCatalogConfig} exactly.
 */
@Configuration
public class CreativeCatalogConfig {

    @Bean
    public CreativeCatalog creativeCatalog() {
        return CreativeCatalog.loadDefault();
    }
}
