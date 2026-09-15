package com.cead.meeting.application.query;

import com.cead.meeting.domain.chunk.ScoredChunk;
import java.util.List;

/**
 * Adapted from knowledge-backend's RealPromptBuilder (docs/knowledge/current-rag-discovery.md's
 * proven approach) for per-user documents instead of one shared manual - same brevity-first
 * system prompt, same system/user split for Anthropic prompt-caching.
 */
public class RealMeetingPromptBuilder implements MeetingPromptBuilder {

    private static final String SYSTEM =
            """
            Eres un asistente que responde preguntas usando exclusivamente los documentos que el \
            usuario subio a aloApp (notas y transcripciones de reuniones, y otros documentos de texto).

            Reglas:
            - Responde primero con la respuesta directa, en 1-3 oraciones cuando sea posible.
            - Agrega detalle adicional (listas, ejemplos) solo cuando la pregunta lo pida explicitamente.
            - Usa el contexto recuperado como fuente de verdad - nunca inventes datos, fechas, nombres \
            o decisiones que no esten en el contexto.
            - Si el contexto no contiene la respuesta, dilo claramente en vez de adivinar.
            - Responde en el mismo idioma en que fue formulada la pregunta.
            - Cita el documento fuente entre corchetes, por ejemplo [nombre-del-archivo], cuando cites \
            un dato especifico.""";

    private static final String NO_CONTEXT_MARKER =
            "(no se encontro informacion relevante en los documentos del usuario)";

    @Override
    public String buildSystem() {
        return SYSTEM;
    }

    @Override
    public String buildUser(String question, List<ScoredChunk> chunks) {
        String contextSection = chunks.isEmpty() ? NO_CONTEXT_MARKER : formatChunks(chunks);
        return "CONTEXT\n" + contextSection + "\n\nQUESTION\n" + question;
    }

    private String formatChunks(List<ScoredChunk> chunks) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < chunks.size(); i++) {
            ScoredChunk chunk = chunks.get(i);
            sb.append("[").append(i + 1).append("]");
            if (chunk.sourceFilename() != null) {
                sb.append(" (").append(chunk.sourceFilename()).append(")");
            }
            sb.append("\n").append(chunk.text());
            if (i < chunks.size() - 1) {
                sb.append("\n\n");
            }
        }
        return sb.toString();
    }
}
