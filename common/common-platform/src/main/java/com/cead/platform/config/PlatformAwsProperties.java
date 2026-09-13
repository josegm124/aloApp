package com.cead.platform.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * AWS resource configuration - region, table names, and the Secrets Manager reference prefix are
 * all environment-driven (never hardcoded), per F002 §7. {@code dynamoDbEndpointOverride} is only
 * ever set for local development against DynamoDB Local; left blank, the AWS SDK talks to real
 * DynamoDB in the configured region.
 */
@ConfigurationProperties(prefix = "app.platform.aws")
public record PlatformAwsProperties(
        String region,
        String dynamoDbEndpointOverride,
        String usersTableName,
        String refreshTokensTableName,
        String integrationsTableName,
        String secretNamePrefix) {

    public PlatformAwsProperties {
        region = region == null || region.isBlank() ? "us-east-1" : region;
        usersTableName = usersTableName == null || usersTableName.isBlank() ? "aloapp-users" : usersTableName;
        refreshTokensTableName =
                refreshTokensTableName == null || refreshTokensTableName.isBlank()
                        ? "aloapp-refresh-tokens"
                        : refreshTokensTableName;
        integrationsTableName =
                integrationsTableName == null || integrationsTableName.isBlank()
                        ? "aloapp-integrations"
                        : integrationsTableName;
        secretNamePrefix =
                secretNamePrefix == null || secretNamePrefix.isBlank() ? "aloapp/users/" : secretNamePrefix;
    }
}
