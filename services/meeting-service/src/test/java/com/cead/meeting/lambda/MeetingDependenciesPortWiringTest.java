package com.cead.meeting.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.meeting.application.port.EmbeddingProvider;
import com.cead.meeting.application.port.MeetingLlmClient;
import com.cead.meeting.application.port.VectorIndexRepository;
import org.junit.jupiter.api.Test;

/**
 * Regression coverage for a real cold-start bug: every Meeting Lambda's no-arg constructor builds
 * a full {@link MeetingDependencies}, but PlatformStack only sets EMBEDDING_FUNCTION_URL/
 * OPENSEARCH_COLLECTION_ENDPOINT/LLM_API_KEY_SECRET_REF on the specific functions that need each
 * port (least privilege). Before this fix, {@code MeetingDependencies} constructed
 * {@code FunctionUrlEmbeddingProvider}/{@code OpenSearchServerlessVectorIndexRepository}/
 * {@code AnthropicMeetingLlmClient} unconditionally, so any Lambda missing one of those env vars
 * crashed at Lambda INIT with a NullPointerException (confirmed live via {@code aws lambda invoke}
 * against MeetingListDocumentsFunction/MeetingDocumentStatusFunction/MeetingRequestUploadFunction/
 * MeetingDeleteDocumentFunction - all four failed with "Runtime.BadFunctionCode" before
 * handleRequest ever ran, stack trace rooted at FunctionUrlEmbeddingProvider's URI.create(null)).
 */
class MeetingDependenciesPortWiringTest {

    @Test
    void blankEmbeddingFunctionUrlYieldsNullProviderInsteadOfThrowing() {
        EmbeddingProvider result = MeetingDependencies.buildEmbeddingProvider(null, "us-east-1");

        assertThat(result).isNull();
    }

    @Test
    void blankEmbeddingFunctionUrlAsEmptyStringAlsoYieldsNull() {
        assertThat(MeetingDependencies.buildEmbeddingProvider("  ", "us-east-1")).isNull();
    }

    @Test
    void configuredEmbeddingFunctionUrlYieldsARealProvider() {
        EmbeddingProvider result = MeetingDependencies.buildEmbeddingProvider("https://example.lambda-url.us-east-1.on.aws/", "us-east-1");

        assertThat(result).isNotNull();
    }

    @Test
    void blankOpenSearchCollectionEndpointYieldsNullVectorIndexInsteadOfThrowing() {
        VectorIndexRepository result = MeetingDependencies.buildVectorIndex(null, "meeting-chunks", "us-east-1");

        assertThat(result).isNull();
    }

    @Test
    void configuredOpenSearchCollectionEndpointYieldsARealVectorIndex() {
        VectorIndexRepository result =
                MeetingDependencies.buildVectorIndex("https://collection.us-east-1.aoss.amazonaws.com", "meeting-chunks", "us-east-1");

        assertThat(result).isNotNull();
    }

    @Test
    void blankLlmApiKeyYieldsNullLlmClientInsteadOfThrowing() {
        MeetingLlmClient result = MeetingDependencies.buildLlmClient(null, "claude-haiku-4-5");

        assertThat(result).isNull();
    }

    @Test
    void configuredLlmApiKeyYieldsARealLlmClient() {
        MeetingLlmClient result = MeetingDependencies.buildLlmClient("sk-test-key", "claude-haiku-4-5");

        assertThat(result).isNotNull();
    }
}
