package com.cead.gcpterraform;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entry point of the GCP Terraform Infrastructure Gate backend. SaaS-only, same shape as
 * gmail-service: no local REST mode, no provider credentials of its own - every tool is a
 * deterministic, stateless computation over {@code common-gcp-terraform}'s catalog (see that
 * module's {@code GcpServiceCatalog}), gated by common-platform's entitlement/usage/audit layer.
 * Nothing here performs an outbound call on startup and there is no scheduler.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class GcpTerraformServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(GcpTerraformServiceApplication.class, args);
    }
}
