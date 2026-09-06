package com.meetingknowledge.backend.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.meetingknowledge.common.model.KnowledgeChunk;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** codex plan §2, §7: Web to Backend contract must serialize exactly as documented in docs/contracts.md. */
class DtoSerializationTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void questionRequestDeserializesFromExactWireShape() throws Exception {
        QuestionRequest request = mapper.readValue(
                "{\"question\":\"¿Qué cabeceras requiere el login?\"}", QuestionRequest.class);

        assertThat(request.question()).isEqualTo("¿Qué cabeceras requiere el login?");
    }

    @Test
    void answerResponseSerializesToExactWireShape() throws Exception {
        String json = mapper.writeValueAsString(new AnswerResponse("la respuesta"));

        assertThat(json).isEqualTo("{\"answer\":\"la respuesta\"}");
    }

    @Test
    void knowledgeChunkRoundTripsThroughJson() throws Exception {
        KnowledgeChunk original = new KnowledgeChunk(
                "doc.pdf::1", "chunk text", 0.92, "proveedor", "doc.pdf", java.util.Map.of("chunk_index", 1));

        String json = mapper.writeValueAsString(original);
        KnowledgeChunk roundTripped = mapper.readValue(json, KnowledgeChunk.class);

        assertThat(roundTripped).isEqualTo(original);
    }
}
