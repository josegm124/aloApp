package com.cead.meeting.application.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.meeting.application.port.TextChunker;
import com.cead.meeting.application.port.TextExtractor;
import com.cead.meeting.domain.document.DocumentStatus;
import com.cead.meeting.domain.document.MeetingDocument;
import com.cead.meeting.domain.exception.TextExtractionException;
import com.cead.meeting.infrastructure.chunk.SimpleTextChunker;
import com.cead.meeting.infrastructure.extract.CompositeTextExtractor;
import com.cead.meeting.support.FakeEmbeddingProvider;
import com.cead.meeting.support.FakeOriginalFileStore;
import com.cead.meeting.support.FakeVectorIndexRepository;
import com.cead.meeting.support.InMemoryMeetingDocumentRepository;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class IngestDocumentUseCaseTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-16T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryMeetingDocumentRepository documentRepository = new InMemoryMeetingDocumentRepository();
    private final FakeOriginalFileStore fileStore = new FakeOriginalFileStore();
    private final FakeVectorIndexRepository vectorIndex = new FakeVectorIndexRepository();

    private IngestDocumentUseCase useCaseWith(TextExtractor extractor, TextChunker chunker) {
        return new IngestDocumentUseCase(documentRepository, fileStore, extractor, chunker, new FakeEmbeddingProvider(), vectorIndex, clock);
    }

    private void seedPendingDocument(String userId, String documentId, String s3Key, byte[] content) {
        Instant now = clock.instant();
        String filename = s3Key.substring(s3Key.lastIndexOf('/') + 1);
        documentRepository.save(new MeetingDocument(documentId, userId, filename, s3Key, DocumentStatus.PENDING, null, 0, now, now));
        fileStore.put(s3Key, content);
    }

    @Test
    void successfulIngestionExtractsChunksEmbedsIndexesAndMarksReady() {
        seedPendingDocument("user-a", "doc-1", "meeting-documents/user-a/doc-1/file.txt", "some meeting notes content".getBytes(StandardCharsets.UTF_8));
        IngestDocumentUseCase useCase = useCaseWith(CompositeTextExtractor.withDefaults(), new SimpleTextChunker());

        useCase.execute(new IngestDocumentCommand("user-a", "doc-1"));

        MeetingDocument result = documentRepository.findByUserIdAndDocumentId("user-a", "doc-1").orElseThrow();
        assertThat(result.status()).isEqualTo(DocumentStatus.READY);
        assertThat(result.chunkCount()).isGreaterThan(0);
        assertThat(result.failureReason()).isNull();
        assertThat(vectorIndex.allIndexed()).isNotEmpty();
        assertThat(vectorIndex.allIndexed()).allMatch(c -> c.userId().equals("user-a") && c.documentId().equals("doc-1"));
    }

    @Test
    void extractionFailureMarksDocumentFailedWithAReasonAndIndexesNothing() {
        seedPendingDocument("user-a", "doc-1", "meeting-documents/user-a/doc-1/file.pdf", "not a real pdf".getBytes(StandardCharsets.UTF_8));
        IngestDocumentUseCase useCase = useCaseWith(CompositeTextExtractor.withDefaults(), new SimpleTextChunker());

        useCase.execute(new IngestDocumentCommand("user-a", "doc-1"));

        MeetingDocument result = documentRepository.findByUserIdAndDocumentId("user-a", "doc-1").orElseThrow();
        assertThat(result.status()).isEqualTo(DocumentStatus.FAILED);
        assertThat(result.failureReason()).isNotBlank();
        assertThat(vectorIndex.allIndexed()).isEmpty();
    }

    @Test
    void emptyExtractedTextMarksDocumentFailedRatherThanIndexingNothingSilently() {
        seedPendingDocument("user-a", "doc-1", "meeting-documents/user-a/doc-1/file.txt", "   ".getBytes(StandardCharsets.UTF_8));
        IngestDocumentUseCase useCase = useCaseWith(CompositeTextExtractor.withDefaults(), new SimpleTextChunker());

        useCase.execute(new IngestDocumentCommand("user-a", "doc-1"));

        assertThat(documentRepository.findByUserIdAndDocumentId("user-a", "doc-1").orElseThrow().status()).isEqualTo(DocumentStatus.FAILED);
    }

    @Test
    void nonexistentDocumentThrowsRatherThanSilentlyDoingNothing() {
        IngestDocumentUseCase useCase = useCaseWith(CompositeTextExtractor.withDefaults(), new SimpleTextChunker());
        org.junit.jupiter.api.Assertions.assertThrows(
                com.cead.meeting.domain.exception.MeetingDocumentNotFoundException.class,
                () -> useCase.execute(new IngestDocumentCommand("user-a", "does-not-exist")));
    }

    @Test
    void aFailureNeverLeavesTheDocumentStuckInProcessing() {
        seedPendingDocument("user-a", "doc-1", "meeting-documents/user-a/doc-1/file.txt", "content".getBytes(StandardCharsets.UTF_8));
        TextExtractor alwaysFails =
                new TextExtractor() {
                    @Override
                    public boolean supports(String extension) {
                        return true;
                    }

                    @Override
                    public String extract(byte[] fileBytes, String filename) {
                        throw new TextExtractionException("boom");
                    }
                };
        IngestDocumentUseCase useCase = useCaseWith(alwaysFails, new SimpleTextChunker());

        useCase.execute(new IngestDocumentCommand("user-a", "doc-1"));

        DocumentStatus finalStatus = documentRepository.findByUserIdAndDocumentId("user-a", "doc-1").orElseThrow().status();
        assertThat(finalStatus).isNotEqualTo(DocumentStatus.PROCESSING);
        assertThat(finalStatus).isEqualTo(DocumentStatus.FAILED);
    }
}
