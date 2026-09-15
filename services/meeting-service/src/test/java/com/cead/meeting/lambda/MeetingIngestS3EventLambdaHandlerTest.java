package com.cead.meeting.lambda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import com.amazonaws.services.lambda.runtime.events.S3Event;
import com.amazonaws.services.lambda.runtime.events.models.s3.S3EventNotification;
import com.cead.meeting.application.ingestion.IngestDocumentUseCase;
import com.cead.meeting.domain.document.DocumentStatus;
import com.cead.meeting.domain.document.MeetingDocument;
import com.cead.meeting.infrastructure.chunk.SimpleTextChunker;
import com.cead.meeting.infrastructure.extract.CompositeTextExtractor;
import com.cead.meeting.support.FakeEmbeddingProvider;
import com.cead.meeting.support.FakeOriginalFileStore;
import com.cead.meeting.support.FakeVectorIndexRepository;
import com.cead.meeting.support.InMemoryMeetingDocumentRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class MeetingIngestS3EventLambdaHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-16T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryMeetingDocumentRepository documentRepository = new InMemoryMeetingDocumentRepository();
    private final FakeOriginalFileStore fileStore = new FakeOriginalFileStore();
    private final FakeVectorIndexRepository vectorIndex = new FakeVectorIndexRepository();

    private S3Event eventFor(String key) {
        var s3Object = new S3EventNotification.S3ObjectEntity(key, 1L, "etag", "version");
        var s3Entity = new S3EventNotification.S3Entity(null, new S3EventNotification.S3BucketEntity("bucket", null, null), s3Object, "1.0");
        var record =
                new S3EventNotification.S3EventNotificationRecord(
                        "us-east-1", "ObjectCreated:Put", "aws:s3", "2026-09-16T00:00:00.000Z", "2.1", null, null, s3Entity, null);
        return new S3Event(List.of(record));
    }

    @Test
    void processesADocumentWhoseKeyMatchesTheExpectedShape() {
        Instant now = clock.instant();
        documentRepository.save(new MeetingDocument("doc-1", "user-a", "notes.txt", "meeting-documents/user-a/doc-1/notes.txt", DocumentStatus.PENDING, null, 0, now, now));
        fileStore.put("meeting-documents/user-a/doc-1/notes.txt", "some notes".getBytes());
        IngestDocumentUseCase useCase =
                new IngestDocumentUseCase(
                        documentRepository, fileStore, CompositeTextExtractor.withDefaults(), new SimpleTextChunker(), new FakeEmbeddingProvider(), vectorIndex, clock);
        var handler = new MeetingIngestS3EventLambdaHandler(useCase);

        handler.handleRequest(eventFor("meeting-documents/user-a/doc-1/notes.txt"), null);

        assertThat(documentRepository.findByUserIdAndDocumentId("user-a", "doc-1").orElseThrow().status()).isEqualTo(DocumentStatus.READY);
    }

    @Test
    void unrecognizedKeyShapeIsSkippedRatherThanCrashingTheLambda() {
        IngestDocumentUseCase useCase =
                new IngestDocumentUseCase(
                        documentRepository, fileStore, CompositeTextExtractor.withDefaults(), new SimpleTextChunker(), new FakeEmbeddingProvider(), vectorIndex, clock);
        var handler = new MeetingIngestS3EventLambdaHandler(useCase);

        assertDoesNotThrow(() -> handler.handleRequest(eventFor("some-other-prefix/whatever"), null));
        assertThat(vectorIndex.allIndexed()).isEmpty();
    }
}
