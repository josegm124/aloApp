package com.cead.meeting.application.document;

import com.cead.meeting.application.ingestion.IngestDocumentUseCase;
import com.cead.meeting.application.port.UploadUrlIssuer;
import com.cead.meeting.domain.document.DocumentStatus;
import com.cead.meeting.domain.document.MeetingDocument;
import com.cead.meeting.domain.document.MeetingDocumentRepository;
import com.cead.meeting.domain.exception.UnsupportedDocumentTypeException;
import java.time.Clock;
import java.util.List;
import java.util.Locale;

/**
 * Step 1 of upload (§9): create the PENDING document record and hand the caller a presigned URL.
 * The actual bytes never pass through this Lambda - the caller uploads directly to S3, whose
 * ObjectCreated event triggers {@link IngestDocumentUseCase} asynchronously. Not a metered
 * execution (§4 only counts a question that reaches the LLM).
 */
public class RegisterDocumentUploadUseCase {

    private static final List<String> SUPPORTED_EXTENSIONS = List.of("txt", "md", "docx", "pdf");

    private final MeetingDocumentRepository documentRepository;
    private final UploadUrlIssuer uploadUrlIssuer;
    private final Clock clock;

    public RegisterDocumentUploadUseCase(
            MeetingDocumentRepository documentRepository, UploadUrlIssuer uploadUrlIssuer, Clock clock) {
        this.documentRepository = documentRepository;
        this.uploadUrlIssuer = uploadUrlIssuer;
        this.clock = clock;
    }

    public RegisterDocumentUploadResult execute(String userId, String filename) {
        String extension = extensionOf(filename);
        if (!SUPPORTED_EXTENSIONS.contains(extension)) {
            throw new UnsupportedDocumentTypeException(filename);
        }

        String documentId = IngestDocumentUseCase.newDocumentId();
        UploadUrlIssuer.PresignedUpload upload = uploadUrlIssuer.issue(userId, documentId, filename);

        var now = clock.instant();
        documentRepository.save(
                new MeetingDocument(documentId, userId, filename, upload.s3Key(), DocumentStatus.PENDING, null, 0, now, now));

        return new RegisterDocumentUploadResult(documentId, upload.url(), upload.method());
    }

    private static String extensionOf(String filename) {
        if (filename == null) {
            return "";
        }
        int dot = filename.lastIndexOf('.');
        return dot < 0 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public record RegisterDocumentUploadResult(String documentId, String uploadUrl, String uploadMethod) {}
}
