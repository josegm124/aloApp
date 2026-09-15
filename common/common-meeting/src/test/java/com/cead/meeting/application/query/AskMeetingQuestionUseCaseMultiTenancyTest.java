package com.cead.meeting.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.meeting.domain.chunk.IndexedChunk;
import com.cead.meeting.support.FakeEmbeddingProvider;
import com.cead.meeting.support.FakeMeetingLlmClient;
import com.cead.meeting.support.FakeVectorIndexRepository;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * §8's gate, at the use-case layer: it must be structurally impossible for one tenant's question
 * to retrieve another's chunks. {@link FakeVectorIndexRepository} genuinely filters by userId
 * (not a stub that ignores it), so this proves {@link AskMeetingQuestionUseCase} passes the
 * authenticated userId through correctly, not that the fake happens to behave.
 */
class AskMeetingQuestionUseCaseMultiTenancyTest {

    private final FakeVectorIndexRepository vectorIndex = new FakeVectorIndexRepository();
    private final FakeMeetingLlmClient llmClient = new FakeMeetingLlmClient();
    private final AskMeetingQuestionUseCase useCase =
            new AskMeetingQuestionUseCase(new FakeEmbeddingProvider(), vectorIndex, new RealMeetingPromptBuilder(), llmClient);

    @Test
    void userACanRetrieveOwnDocumentButNotUserBs() {
        vectorIndex.index(
                List.of(
                        new IndexedChunk("a-chunk-1", "user-a", "doc-a", 0, "User A's private content", new float[] {1f}, "a.txt", Instant.now())));
        vectorIndex.index(
                List.of(
                        new IndexedChunk("b-chunk-1", "user-b", "doc-b", 0, "User B's private content", new float[] {1f}, "b.txt", Instant.now())));

        AskMeetingQuestionResult resultForA = useCase.execute("user-a", "what does my document say?");
        AskMeetingQuestionResult resultForB = useCase.execute("user-b", "what does my document say?");

        assertThat(resultForA.sources()).hasSize(1);
        assertThat(resultForA.sources().get(0).documentId()).isEqualTo("doc-a");
        assertThat(resultForA.sources()).noneMatch(s -> s.documentId().equals("doc-b"));

        assertThat(resultForB.sources()).hasSize(1);
        assertThat(resultForB.sources().get(0).documentId()).isEqualTo("doc-b");
        assertThat(resultForB.sources()).noneMatch(s -> s.documentId().equals("doc-a"));
    }

    @Test
    void promptSentToLlmForUserANeverContainsUserBsText() {
        vectorIndex.index(
                List.of(
                        new IndexedChunk(
                                "b-chunk-1", "user-b", "doc-b", 0, "SECRET_ONLY_USER_B_SHOULD_SEE_THIS", new float[] {1f}, "b.txt", Instant.now())));

        useCase.execute("user-a", "any question");

        assertThat(llmClient.lastRequest.userMessage()).doesNotContain("SECRET_ONLY_USER_B_SHOULD_SEE_THIS");
    }

    @Test
    void aBlankUserIdIsRejectedRatherThanSilentlySearchingEverything() {
        assertThatThrownBy(() -> useCase.execute("", "question")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> useCase.execute(null, "question")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aBlankQuestionIsRejectedBeforeAnyRetrievalOrLlmCall() {
        assertThatThrownBy(() -> useCase.execute("user-a", "")).isInstanceOf(IllegalArgumentException.class);
        assertThat(vectorIndex.searchCallCount).isZero();
    }
}
