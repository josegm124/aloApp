package com.meetingknowledge.retrieval.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.meetingknowledge.common.model.KnowledgeChunk;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** codex plan §9: search_knowledge contract must serialize exactly as documented in docs/contracts.md. */
class DtoSerializationTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void searchKnowledgeRequestDeserializesFromExactWireShape() throws Exception {
        SearchKnowledgeRequest request = mapper.readValue(
                "{\"question\":\"¿Cómo se crea una orden?\"}", SearchKnowledgeRequest.class);

        assertThat(request.question()).isEqualTo("¿Cómo se crea una orden?");
    }

    @Test
    void searchKnowledgeResponseRoundTripsWithFullMetadata() throws Exception {
        KnowledgeChunk chunk = new KnowledgeChunk(
                "doc.pdf::38", "cabecera text", 0.921, "proveedor", "doc.pdf",
                Map.of("section_title", "Cabeceras requeridas", "chunk_index", 38));
        SearchKnowledgeResponse original = new SearchKnowledgeResponse(List.of(chunk));

        String json = mapper.writeValueAsString(original);
        SearchKnowledgeResponse roundTripped = mapper.readValue(json, SearchKnowledgeResponse.class);

        assertThat(roundTripped).isEqualTo(original);
    }

    @Test
    void searchKnowledgeResponseSerializesEmptyChunksAsEmptyArray() throws Exception {
        String json = mapper.writeValueAsString(new SearchKnowledgeResponse(List.of()));

        assertThat(json).isEqualTo("{\"chunks\":[]}");
    }
}
