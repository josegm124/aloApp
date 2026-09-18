package com.cead.creativedirection;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entry point of the Creative Direction / Visual Prompt Gate backend. SaaS-only, same shape as
 * gmail-service/gcp-terraform-service: no local REST mode, no image generation of any kind - every
 * call is a deterministic completion of a creative brief from {@code common-creative-direction}'s
 * catalog, gated by common-platform's entitlement/usage/audit layer. Nothing here performs an
 * outbound call on startup and there is no scheduler.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class CreativeDirectionServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(CreativeDirectionServiceApplication.class, args);
    }
}
