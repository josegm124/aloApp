package com.cead.meeting.application.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.meeting.domain.document.DocumentStatus;
import com.cead.meeting.domain.exception.UnsupportedDocumentTypeException;
import com.cead.meeting.support.FakeUploadUrlIssuer;
import com.cead.meeting.support.InMemoryMeetingDocumentRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class RegisterDocumentUploadUseCaseTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-16T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryMeetingDocumentRepository documentRepository = new InMemoryMeetingDocumentRepository();
    private final RegisterDocumentUploadUseCase useCase =
            new RegisterDocumentUploadUseCase(documentRepository, new FakeUploadUrlIssuer(), clock);

    @Test
    void createsAPendingDocumentAndReturnsAPresignedUploadTarget() {
        var result = useCase.execute("user-a", "meeting-notes.txt");

        assertThat(result.documentId()).isNotBlank();
        assertThat(result.uploadUrl()).isNotBlank();
        assertThat(result.uploadMethod()).isEqualTo("PUT");

        var document = documentRepository.findByUserIdAndDocumentId("user-a", result.documentId()).orElseThrow();
        assertThat(document.status()).isEqualTo(DocumentStatus.PENDING);
        assertThat(document.userId()).isEqualTo("user-a");
        assertThat(document.originalFilename()).isEqualTo("meeting-notes.txt");
    }

    @Test
    void acceptsEveryV1SupportedExtension() {
        assertThat(useCase.execute("user-a", "a.txt").documentId()).isNotBlank();
        assertThat(useCase.execute("user-a", "a.md").documentId()).isNotBlank();
        assertThat(useCase.execute("user-a", "a.docx").documentId()).isNotBlank();
        assertThat(useCase.execute("user-a", "a.pdf").documentId()).isNotBlank();
    }

    @Test
    void rejectsAnUnsupportedExtensionBeforeCreatingAnyRecordOrPresignedUrl() {
        assertThatThrownBy(() -> useCase.execute("user-a", "spreadsheet.xlsx")).isInstanceOf(UnsupportedDocumentTypeException.class);
        assertThat(documentRepository.findByUserId("user-a")).isEmpty();
    }
}
