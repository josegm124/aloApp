package com.cead.platform.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Table names for the three DynamoDB tables F003 introduces (Entitlements, Usage, Audit). Kept
 * separate from {@link PlatformAwsProperties} (frozen with F001/F002) rather than adding fields
 * there, since every existing F001/F002 call site constructs that record positionally and
 * extending its arity would touch already-frozen files for no functional benefit - this is purely
 * additive config for resources F002 never needed.
 */
@ConfigurationProperties(prefix = "app.platform.aws.catalog")
public record PlatformCatalogAwsProperties(String entitlementsTableName, String usageTableName, String auditTableName) {

    public PlatformCatalogAwsProperties {
        entitlementsTableName =
                entitlementsTableName == null || entitlementsTableName.isBlank()
                        ? "aloapp-entitlements"
                        : entitlementsTableName;
        usageTableName = usageTableName == null || usageTableName.isBlank() ? "aloapp-usage" : usageTableName;
        auditTableName = auditTableName == null || auditTableName.isBlank() ? "aloapp-audit" : auditTableName;
    }
}
