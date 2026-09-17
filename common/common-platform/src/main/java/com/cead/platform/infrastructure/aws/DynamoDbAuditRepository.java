package com.cead.platform.infrastructure.aws;

import com.cead.platform.config.PlatformCatalogAwsProperties;
import com.cead.platform.domain.audit.AuditRecord;
import com.cead.platform.domain.audit.AuditRepository;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;

@Repository
public class DynamoDbAuditRepository implements AuditRepository {

    private final DynamoDbTable<AuditItem> table;

    public DynamoDbAuditRepository(DynamoDbEnhancedClient enhancedClient, PlatformCatalogAwsProperties properties) {
        this.table = enhancedClient.table(properties.auditTableName(), TableSchema.fromBean(AuditItem.class));
    }

    @Override
    public void record(AuditRecord record) {
        AuditItem item = new AuditItem();
        item.setUserId(record.userId());
        item.setExecutionId(record.executionId());
        item.setProduct(record.product());
        item.setAction(record.action());
        item.setSuccess(record.success());
        item.setOccurredAt(record.occurredAt().toString());
        item.setErrorCode(record.errorCode());
        item.setDurationMs(record.durationMs());
        table.putItem(item);
    }
}
