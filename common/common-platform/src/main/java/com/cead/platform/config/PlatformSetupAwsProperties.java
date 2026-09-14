package com.cead.platform.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Table name for the setup-sessions DynamoDB table Stage 4 introduces. Kept separate from
 * {@link PlatformAwsProperties}/{@link PlatformCatalogAwsProperties} (both frozen with earlier
 * stages) for the exact reason {@link PlatformCatalogAwsProperties}'s own javadoc gives: purely
 * additive config for a resource earlier stages never needed, with zero blast radius on either
 * already-frozen record's call sites.
 */
@ConfigurationProperties(prefix = "app.platform.aws.setup")
public record PlatformSetupAwsProperties(String setupSessionsTableName) {

    public PlatformSetupAwsProperties {
        setupSessionsTableName =
                setupSessionsTableName == null || setupSessionsTableName.isBlank()
                        ? "aloapp-setup-sessions"
                        : setupSessionsTableName;
    }
}
