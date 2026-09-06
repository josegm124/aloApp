package com.meetingknowledge.backend.prompt;

import com.meetingknowledge.common.model.KnowledgeChunk;
import com.meetingknowledge.backend.model.RetrievedContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** codex plan section 15/28: 1 chunk, several chunks, 0 chunks, large chunks, long question. */
class RealPromptBuilderTest {

    private final RealPromptBuilder promptBuilder = new RealPromptBuilder();

    private KnowledgeChunk chunk(String id, String text, String document) {
        return new KnowledgeChunk(id, text, 0.9, "proveedor", document, Map.of());
    }

    @Test
    void oneChunkIsIncludedWithItsSourceDocument() {
        RetrievedContext context = new RetrievedContext(List.of(
                chunk("doc.pdf::1", "El operador no puede modificar datos fiscales.", "doc.pdf")));

        String user = promptBuilder.buildUser("¿Quién puede modificar los datos fiscales?", context);

        assertThat(user).contains("El operador no puede modificar datos fiscales.");
        assertThat(user).contains("(doc.pdf)");
        assertThat(user).contains("QUESTION\n¿Quién puede modificar los datos fiscales?");
    }

    @Test
    void severalChunksAreAllIncludedAndNumbered() {
        RetrievedContext context = new RetrievedContext(List.of(
                chunk("a::1", "primer chunk", "a.pdf"),
                chunk("b::2", "segundo chunk", "b.pdf"),
                chunk("c::3", "tercer chunk", "c.pdf")));

        String user = promptBuilder.buildUser("pregunta", context);

        assertThat(user).contains("[1]").contains("primer chunk");
        assertThat(user).contains("[2]").contains("segundo chunk");
        assertThat(user).contains("[3]").contains("tercer chunk");
    }

    @Test
    void zeroChunksProducesAnExplicitNoContextMarkerNotAnEmptySection() {
        RetrievedContext context = new RetrievedContext(List.of());

        String user = promptBuilder.buildUser("pregunta sin contexto", context);

        assertThat(user).contains("no se encontró información relevante");
    }

    @Test
    void largeChunkTextIsNotTruncated() {
        String longText = "palabra ".repeat(2000).strip();
        RetrievedContext context = new RetrievedContext(List.of(chunk("big::1", longText, "big.pdf")));

        String user = promptBuilder.buildUser("pregunta", context);

        assertThat(user).contains(longText);
    }

    @Test
    void longQuestionIsNotTruncated() {
        String longQuestion = "¿" + "muy ".repeat(1000) + "larga pregunta?";

        String user = promptBuilder.buildUser(longQuestion, new RetrievedContext(List.of()));

        assertThat(user).endsWith("QUESTION\n" + longQuestion);
    }

    @Test
    void systemInstructionsAskForDirectAnswerFirstBrevityAndLanguageMatching() {
        String system = promptBuilder.buildSystem();

        assertThat(system).contains("Responde primero con la respuesta directa");
        assertThat(system).contains("Responde en el mismo idioma en que fue formulada la pregunta");
        assertThat(system).contains("No inventes decisiones");
        assertThat(system).contains("preferí la respuesta más corta que responda con precisión");
    }

    @Test
    void systemPromptIsIdenticalAcrossCallsRegardlessOfContext() {
        // Stable across every request - this is the prompt-cache prefix AnthropicLlmClient relies on.
        String first = promptBuilder.buildSystem();
        String second = promptBuilder.buildSystem();

        assertThat(first).isEqualTo(second);
    }
}
