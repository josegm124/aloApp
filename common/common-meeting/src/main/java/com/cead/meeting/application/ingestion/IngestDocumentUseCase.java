package com.cead.meeting.application.ingestion;

import com.cead.meeting.application.port.EmbeddingProvider;
import com.cead.meeting.application.port.OriginalFileStore;
import com.cead.meeting.application.port.TextChunker;
import com.cead.meeting.application.port.TextExtractor;
import com.cead.meeting.application.port.VectorIndexRepository;
import com.cead.meeting.domain.chunk.IndexedChunk;
import com.cead.meeting.domain.document.DocumentStatus;
import com.cead.meeting.domain.document.MeetingDocument;
import com.cead.meeting.domain.document.MeetingDocumentRepository;
import com.cead.meeting.domain.exception.MeetingDocumentNotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * upload -&gt; validate -&gt; extract text -&gt; chunk -&gt; embed -&gt; index (§9). Runs
 * asynchronously, triggered by the S3 upload event, never synchronously inside the upload request
 * (§9: don't risk exceeding the HTTP/Lambda timeout on a large document).
 *
 * <p>Every failure path marks the document FAILED with a reason and returns cleanly - it never
 * leaves a document stuck in PROCESSING, and it never indexes a partial chunk set: chunks are only
 * written to OpenSearch once extraction and embedding have both fully succeeded.
 */
public class IngestDocumentUseCase {

    private static final Logger log = LoggerFactory.getLogger(IngestDocumentUseCase.class);

    private final MeetingDocumentRepository documentRepository;
    private final OriginalFileStore fileStore;
    private final TextExtractor textExtractor;
    private final TextChunker chunker;
    private final EmbeddingProvider embeddingProvider;
    private final VectorIndexRepository vectorIndex;
    private final Clock clock;

    public IngestDocumentUseCase(
            MeetingDocumentRepository documentRepository,
            OriginalFileStore fileStore,
            TextExtractor textExtractor,
            TextChunker chunker,
            EmbeddingProvider embeddingProvider,
            VectorIndexRepository vectorIndex,
            Clock clock) {
        this.documentRepository = documentRepository;
        this.fileStore = fileStore;
        this.textExtractor = textExtractor;
        this.chunker = chunker;
        this.embeddingProvider = embeddingProvider;
        this.vectorIndex = vectorIndex;
        this.clock = clock;
    }

    public void execute(IngestDocumentCommand command) {
        MeetingDocument document =
                documentRepository
                        .findByUserIdAndDocumentId(command.userId(), command.documentId())
                        .orElseThrow(() -> new MeetingDocumentNotFoundException(command.documentId()));

        documentRepository.save(document.withStatus(DocumentStatus.PROCESSING, clock.instant()));
        log.info(
                "stage=ingest_start documentId={} filename={}",
                document.documentId(),
                document.originalFilename());

        try {
            byte[] fileBytes = fileStore.read(document.userId(), document.documentId(), document.s3Key());
            String text = textExtractor.extract(fileBytes, document.originalFilename());
            if (text == null || text.isBlank()) {
                throw new IllegalStateException("Extracted text is empty");
            }

            List<String> chunkTexts = chunker.chunk(text);
            if (chunkTexts.isEmpty()) {
                throw new IllegalStateException("Chunking produced no chunks");
            }

            Instant now = clock.instant();
            List<IndexedChunk> chunks =
                    IntStream.range(0, chunkTexts.size())
                            .mapToObj(
                                    i ->
                                            new IndexedChunk(
                                                    document.documentId() + "-" + i,
                                                    document.userId(),
                                                    document.documentId(),
                                                    i,
                                                    chunkTexts.get(i),
                                                    embeddingProvider.embedPassage(chunkTexts.get(i)),
                                                    document.originalFilename(),
                                                    now))
                            .toList();

            vectorIndex.index(chunks);
            documentRepository.save(document.withReady(chunks.size(), clock.instant()));
            log.info("stage=ingest_end documentId={} chunkCount={}", document.documentId(), chunks.size());
        } catch (RuntimeException e) {
            log.warn("stage=ingest_failed documentId={} reason={}", document.documentId(), e.getMessage());
            documentRepository.save(document.withFailure(safeReason(e), clock.instant()));
        }
    }

    /** Never leaks a stack trace or raw exception class name into user-visible document status. */
    private static String safeReason(RuntimeException e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? "Ingestion failed." : message;
    }

    public static String newDocumentId() {
        return UUID.randomUUID().toString();
    }
}
