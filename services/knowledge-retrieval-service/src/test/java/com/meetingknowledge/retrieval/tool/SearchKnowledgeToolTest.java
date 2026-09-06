package com.meetingknowledge.retrieval.tool;

import com.meetingknowledge.common.model.KnowledgeChunk;
import com.meetingknowledge.retrieval.service.KnowledgeSearchService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SearchKnowledgeToolTest {

    @Test
    void delegatesToSearchService() {
        KnowledgeSearchService service = mock(KnowledgeSearchService.class);
        List<KnowledgeChunk> expected = List.of(
                new KnowledgeChunk("id-1", "text", 0.9, "proveedor", "doc.pdf", Map.of())
        );
        when(service.search("question")).thenReturn(expected);

        SearchKnowledgeTool tool = new SearchKnowledgeTool(service);

        assertEquals(expected, tool.searchKnowledge("question"));
    }

    @Test
    void rejectsBlankQuestion() {
        SearchKnowledgeTool tool = new SearchKnowledgeTool(mock(KnowledgeSearchService.class));

        assertThrows(IllegalArgumentException.class, () -> tool.searchKnowledge(" "));
    }
}
