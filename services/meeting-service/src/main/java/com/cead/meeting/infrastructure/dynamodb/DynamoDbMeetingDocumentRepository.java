package com.cead.meeting.infrastructure.dynamodb;

import com.cead.meeting.domain.document.DocumentStatus;
import com.cead.meeting.domain.document.MeetingDocument;
import com.cead.meeting.domain.document.MeetingDocumentRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;

public class DynamoDbMeetingDocumentRepository implements MeetingDocumentRepository {

    private final DynamoDbTable<MeetingDocumentItem> table;

    public DynamoDbMeetingDocumentRepository(DynamoDbEnhancedClient enhancedClient, String tableName) {
        this.table = enhancedClient.table(tableName, TableSchema.fromBean(MeetingDocumentItem.class));
    }

    @Override
    public void save(MeetingDocument document) {
        table.putItem(toItem(document));
    }

    @Override
    public Optional<MeetingDocument> findByUserIdAndDocumentId(String userId, String documentId) {
        return Optional.ofNullable(table.getItem(Key.builder().partitionValue(userId).sortValue(documentId).build()))
                .map(DynamoDbMeetingDocumentRepository::toDomain);
    }

    @Override
    public List<MeetingDocument> findByUserId(String userId) {
        return table.query(QueryConditional.keyEqualTo(Key.builder().partitionValue(userId).build()))
                .items()
                .stream()
                .map(DynamoDbMeetingDocumentRepository::toDomain)
                .toList();
    }

    @Override
    public void delete(String userId, String documentId) {
        table.deleteItem(Key.builder().partitionValue(userId).sortValue(documentId).build());
    }

    private static MeetingDocumentItem toItem(MeetingDocument document) {
        MeetingDocumentItem item = new MeetingDocumentItem();
        item.setUserId(document.userId());
        item.setDocumentId(document.documentId());
        item.setOriginalFilename(document.originalFilename());
        item.setS3Key(document.s3Key());
        item.setStatus(document.status().name());
        item.setFailureReason(document.failureReason());
        item.setChunkCount(document.chunkCount());
        item.setCreatedAt(document.createdAt().toString());
        item.setUpdatedAt(document.updatedAt().toString());
        return item;
    }

    private static MeetingDocument toDomain(MeetingDocumentItem item) {
        return new MeetingDocument(
                item.getDocumentId(),
                item.getUserId(),
                item.getOriginalFilename(),
                item.getS3Key(),
                DocumentStatus.valueOf(item.getStatus()),
                item.getFailureReason(),
                item.getChunkCount() == null ? 0 : item.getChunkCount(),
                Instant.parse(item.getCreatedAt()),
                Instant.parse(item.getUpdatedAt()));
    }
}
