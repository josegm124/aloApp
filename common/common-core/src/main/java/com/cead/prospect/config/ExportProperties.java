package com.cead.prospect.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Where exported files are written.
 *
 * <p>{@code baseDirectory} supports {@code ~} and {@code ${user.home}}; it is resolved once by
 * {@code ExportPathResolver}. Subdirectories ({@code mailchimp/}, {@code lusha/}, {@code imports/})
 * are created on demand.
 */
@ConfigurationProperties(prefix = "app.export")
@Validated
public record ExportProperties(
        @NotBlank String baseDirectory,
        /** Rows above which the writer streams to disk instead of holding the workbook in memory. */
        int streamingRowThreshold) {

    public ExportProperties {
        if (streamingRowThreshold <= 0) {
            streamingRowThreshold = 5_000;
        }
    }
}
