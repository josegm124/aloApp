package com.meetingknowledge.backend.prompt;

import com.meetingknowledge.backend.engine.PromptBuilder;
import com.meetingknowledge.common.model.KnowledgeChunk;
import com.meetingknowledge.backend.model.RetrievedContext;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * codex plan section 15. Provider-agnostic: only produces prompt text, never talks to an LLM SDK.
 * Empty context is made explicit in the prompt itself (section 18) rather than silently omitted,
 * so the model doesn't infer context that isn't there.
 *
 * System/user split so systemPrompt() is a stable, identical-every-request string - AnthropicLlmClient
 * uses it as a cache_control prefix (unlike the retrieved-context user turn, which differs per
 * question and can't be cached the same way). Biased toward brevity by default (not a hard length
 * limit - codex plan section 15 explicitly forbids truncating a useful answer) after measuring
 * (docs/latency-report.md) that LLM generation, not retrieval, is ~98% of end-to-end latency -
 * shorter answers are the single largest lever on both latency and cost available without
 * changing model or architecture.
 */
@Component
public class RealPromptBuilder implements PromptBuilder {

    private static final String SYSTEM = """
            Eres un asistente para reuniones técnicas.

            Reglas:
            - Responde primero con la respuesta directa, en 1-3 oraciones cuando sea posible.
            - Agregá detalle adicional (listas, tablas, ejemplos) solo cuando la pregunta lo pida explícitamente, o cuando sea la única forma clara de responder (por ejemplo, enumerar varios valores). Por defecto, preferí la respuesta más corta que responda con precisión.
            - Usa el contexto recuperado como fuente de verdad para decisiones del proyecto.
            - Puedes explicar conceptos técnicos usando conocimiento general.
            - No inventes decisiones, fechas, responsables o reglas internas.
            - Si el contexto no contiene la respuesta, dilo claramente.
            - Responde en el mismo idioma en que fue formulada la pregunta.
            - Mantené la respuesta lo suficientemente corta para poder leerla durante una reunión, sin sacrificar precisión.""";

    private static final String NO_CONTEXT_MARKER =
            "(no se encontró información relevante en la base de conocimiento)";

    @Override
    public String buildSystem() {
        return SYSTEM;
    }

    @Override
    public String buildUser(String question, RetrievedContext context) {
        String contextSection = context.isEmpty()
                ? NO_CONTEXT_MARKER
                : formatChunks(context.chunks());

        return "CONTEXT\n" + contextSection
                + "\n\nQUESTION\n" + question;
    }

    private String formatChunks(List<KnowledgeChunk> chunks) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < chunks.size(); i++) {
            KnowledgeChunk chunk = chunks.get(i);
            sb.append("[").append(i + 1).append("]");
            if (chunk.document() != null) {
                sb.append(" (").append(chunk.document()).append(")");
            }
            sb.append("\n").append(chunk.text());
            if (i < chunks.size() - 1) {
                sb.append("\n\n");
            }
        }
        return sb.toString();
    }
}
