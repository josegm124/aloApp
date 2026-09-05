package com.cead.prospect;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entry point of the Lusha backend.
 *
 * <p>Stateless and database-free: prospect data fetched from Lusha lives only for the duration of
 * a single execution and is then written to an .xlsx file. Nothing here performs an outbound call
 * on startup, and there is no scheduler — every Lusha operation spends credits, so it is always
 * somebody's explicit, on-demand decision.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class LushaServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(LushaServiceApplication.class, args);
    }
}
