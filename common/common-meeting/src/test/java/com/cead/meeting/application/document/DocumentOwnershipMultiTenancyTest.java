package com.cead.meeting.application.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.meeting.domain.chunk.IndexedChunk;
import com.cead.meeting.domain.document.DocumentStatus;
import com.cead.meeting.domain.document.MeetingDocument;
import com.cead.meeting.domain.exception.MeetingDocumentNotFoundException;
import com.cead.meeting.support.FakeOriginalFileStore;
import com.cead.meeting.support.FakeVectorIndexRepository;
import com.cead.meeting.support.InMemoryMeetingDocumentRepository;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** §8's gate for document status/delete: "A cannot fetch/delete B document, B cannot fetch/delete A document." */
class DocumentOwnershipMultiTenancyTest {

    private final InMemoryMeetingDocumentRepository documentRepository = new InMemoryMeetingDocumentRepository();
    private final FakeVectorIndexRepository vectorIndex = new FakeVectorIndexRepository();
    private final FakeOriginalFileStore fileStore = new FakeOriginalFileStore();
    private final GetDocumentStatusUseCase getStatusUseCase = new GetDocumentStatusUseCase(documentRepository);
    private final DeleteDocumentUseCase deleteUseCase = new DeleteDocumentUseCase(documentRepository, vectorIndex, fileStore);

    @BeforeEach
    void seedBothUsersDocuments() {
        Instant now = Instant.now();
        documentRepository.save(new MeetingDocument("doc-a", "user-a", "a.txt", "meeting-documents/user-a/doc-a/a.txt", DocumentStatus.READY, null, 1, now, now));
        documentRepository.save(new MeetingDocument("doc-b", "user-b", "b.txt", "meeting-documents/user-b/doc-b/b.txt", DocumentStatus.READY, null, 1, now, now));
        vectorIndex.index(java.util.List.of(new IndexedChunk("a-chunk-1", "user-a", "doc-a", 0, "a", new float[] {1f}, "a.txt", now)));
        vectorIndex.index(java.util.List.of(new IndexedChunk("b-chunk-1", "user-b", "doc-b", 0, "b", new float[] {1f}, "b.txt", now)));
        fileStore.put("meeting-documents/user-a/doc-a/a.txt", "a".getBytes());
        fileStore.put("meeting-documents/user-b/doc-b/b.txt", "b".getBytes());
    }

    @Test
    void userACanFetchOwnDocumentStatus() {
        MeetingDocument result = getStatusUseCase.execute("user-a", "doc-a");
        assertThat(result.documentId()).isEqualTo("doc-a");
    }

    @Test
    void userACannotFetchUserBsDocumentStatus() {
        assertThatThrownBy(() -> getStatusUseCase.execute("user-a", "doc-b")).isInstanceOf(MeetingDocumentNotFoundException.class);
    }

    @Test
    void userBCannotFetchUserAsDocumentStatus() {
        assertThatThrownBy(() -> getStatusUseCase.execute("user-b", "doc-a")).isInstanceOf(MeetingDocumentNotFoundException.class);
    }

    @Test
    void userACannotDeleteUserBsDocumentAndUserBsDataSurvives() {
        assertThatThrownBy(() -> deleteUseCase.execute("user-a", "doc-b")).isInstanceOf(MeetingDocumentNotFoundException.class);

        assertThat(documentRepository.findByUserIdAndDocumentId("user-b", "doc-b")).isPresent();
        assertThat(vectorIndex.allIndexed()).anyMatch(c -> c.documentId().equals("doc-b"));
        assertThat(fileStore.deletedKeys).isEmpty();
    }

    @Test
    void userBCannotDeleteUserAsDocumentAndUserAsDataSurvives() {
        assertThatThrownBy(() -> deleteUseCase.execute("user-b", "doc-a")).isInstanceOf(MeetingDocumentNotFoundException.class);

        assertThat(documentRepository.findByUserIdAndDocumentId("user-a", "doc-a")).isPresent();
        assertThat(vectorIndex.allIndexed()).anyMatch(c -> c.documentId().equals("doc-a"));
    }

    @Test
    void userACanDeleteOwnDocumentAndOnlyOwnData() {
        deleteUseCase.execute("user-a", "doc-a");

        assertThat(documentRepository.findByUserIdAndDocumentId("user-a", "doc-a")).isEmpty();
        assertThat(vectorIndex.allIndexed()).noneMatch(c -> c.documentId().equals("doc-a"));
        // User B's document is completely untouched by deleting user A's.
        assertThat(documentRepository.findByUserIdAndDocumentId("user-b", "doc-b")).isPresent();
        assertThat(vectorIndex.allIndexed()).anyMatch(c -> c.documentId().equals("doc-b"));
    }

    @Test
    void deletedDocumentsChunksAreNoLongerRetrievableViaSearchNotJustGoneFromTheIndexedList() {
        // Proves retrievability, not just internal state: search() is the exact path
        // AskMeetingQuestionUseCase uses, so this is what "doc A chunks no longer retrievable"
        // (not merely "the DynamoDB row is gone") actually means for a live RAG answer.
        assertThat(vectorIndex.search("user-a", new float[] {1f}, 10))
                .as("doc-a's chunk is searchable before delete")
                .anyMatch(chunk -> chunk.documentId().equals("doc-a"));

        deleteUseCase.execute("user-a", "doc-a");

        assertThat(vectorIndex.search("user-a", new float[] {1f}, 10))
                .as("doc-a's chunk must no longer be retrievable after delete")
                .noneMatch(chunk -> chunk.documentId().equals("doc-a"));
        // User B's chunk is untouched by deleting user A's document.
        assertThat(vectorIndex.search("user-b", new float[] {1f}, 10)).anyMatch(chunk -> chunk.documentId().equals("doc-b"));
    }

    @Test
    void listDocumentsOnlyEverReturnsTheCallersOwn() {
        ListDocumentsUseCase listUseCase = new ListDocumentsUseCase(documentRepository);

        assertThat(listUseCase.execute("user-a")).extracting(MeetingDocument::documentId).containsExactly("doc-a");
        assertThat(listUseCase.execute("user-b")).extracting(MeetingDocument::documentId).containsExactly("doc-b");
    }
}
