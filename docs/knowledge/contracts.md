# Contracts

Frozen interfaces between components (codex plan §24, Gate 2: swapping the LLM provider or the
MCP implementation must never require changing the Web ↔ Backend contract below). Reflects what
is actually implemented as of F03, not aspirational design.

## 1. Web App → Backend

```http
POST /api/questions
Content-Type: application/json
```

Request (`services/knowledge-backend/.../model/QuestionRequest.java`):
```json
{ "question": "¿Qué cabeceras requiere el login?" }
```
Exactly one question per request. No batching, no client-supplied `topK`/index/model.

Response, 200 (`AnswerResponse.java`):
```json
{ "answer": "..." }
```

Errors:
| Status | Condition | Implemented |
|---|---|---|
| 400 | blank/missing `question` | ✅ `QuestionController` |
| 502 | LLM provider failure | ⏳ F07 |
| 503 | MCP/OpenSearch unavailable | ⏳ F04 |
| 504 | dependency timeout | ⏳ F04 |
| 500 | unclassified internal error | Spring default until a `@ControllerAdvice` is added |

**Streaming** (planned, F09 — not yet implemented): `POST /api/questions/stream`, SSE events
`start` → `delta`* → `done`. Contract not yet frozen; will be added here when F09 lands.

## 2. Backend → MCP (`search_knowledge`)

Currently a plain REST call (temporary transport, see §3) rather than real MCP Streamable HTTP —
that swap is F04's scope and must not change this shape.

```http
POST http://localhost:8081/tools/search_knowledge
Content-Type: application/json
```

Request (`services/knowledge-retrieval-service/.../web/SearchKnowledgeRequest.java`):
```json
{ "question": "..." }
```

Response (`SearchKnowledgeResponse.java`):
```json
{
  "chunks": [
    {
      "id": "Manual de Integración_APIS-FKNET.pdf::38",
      "text": "...",
      "score": 0.92199254,
      "source": "proveedor",
      "document": "Manual de Integración_APIS-FKNET.pdf",
      "metadata": {
        "section_title": "...",
        "section_path": "...",
        "chunk_index": 38,
        "page_range": [26, 26],
        "word_count": 38,
        "parent_section": "...",
        "prev_chunk_id": null,
        "next_chunk_id": "Manual de Integración_APIS-FKNET.pdf::39"
      }
    }
  ]
}
```

`source` = the index's `source_category` field (observed value: `"proveedor"`). `document` = the
index's `source_file`. Fields match exactly what's in `finkok-manual` (docs/current-rag-discovery.md)
— nothing invented, nothing dropped.

No `topK`, index name, model, or credentials are exposed in this contract — those are server-side
config (`RETRIEVAL_TOP_K`, `OPENSEARCH_*`, `EMBEDDING_*` env vars).

Errors: 400 on blank question (mirrors the Web→Backend contract). 503-equivalent behavior for
OpenSearch/embedding-service unavailability is not yet mapped to a specific HTTP status — currently
surfaces as a generic 500 (`OpenSearchException`/`EmbeddingServiceException` → Spring default error
body). Mapping this to 503 at the backend boundary is F04's job (`McpKnowledgeRetriever` error
mapping).

## 3. Transport note (temporary, until F04)

`POST /tools/search_knowledge` stands in for real MCP Streamable HTTP. The core chain
(`SearchKnowledgeTool` → `KnowledgeSearchService` → `OpenSearchRepository`) is transport-agnostic
(codex plan §10) — only `SearchKnowledgeController` (the web layer) and the backend's future MCP
client are expected to change when F04 wires the real transport. This contract (request/response
shape above) is what must survive that swap.

## 4. KnowledgeEngine / LlmClient interfaces (backend)

```java
public interface KnowledgeEngine {
    AnswerResponse answer(String question);
}

public interface KnowledgeRetriever {
    RetrievedContext retrieve(String question);
}

public interface PromptBuilder {
    String build(String question, RetrievedContext context);
}

public interface LlmClient {
    LlmResponse generate(LlmRequest request);
}
```

Current wiring (`DefaultKnowledgeEngine`): `StubKnowledgeRetriever` (F04 replaces with
`McpKnowledgeRetriever`) → `StubPromptBuilder` (F06 replaces with the real prompt template) →
`FakeLlmClient` (F07 replaces with `AnthropicLlmClient`, selected via `LLM_PROVIDER`). None of
these swaps should require touching `QuestionController` or this file's §1 contract — that's the
whole point of Gate 2/Gate 7.

## 5. Domain records (backend)

```java
record QuestionRequest(String question) {}
record AnswerResponse(String answer) {}
record KnowledgeChunk(String id, String text, Double score, String source, Map<String,Object> metadata) {}
record RetrievedContext(List<KnowledgeChunk> chunks) {}
record LlmRequest(String prompt) {}
record LlmResponse(String text) {}
```

## 6. Dónde vive cada contrato ahora (post desacoplamiento)

La reestructuración en `.claude/EPCC_PLAN_decoupling.md` movió código pero **no cambió ninguna
forma JSON de este documento**. Solo cambiaron las rutas Java:

| Tipo | Antes | Ahora |
|---|---|---|
| `KnowledgeChunk` | duplicado en `backend/.../model/` y `mcp-knowledge-server/.../model/` | uno solo, `common/common-knowledge/.../common/model/KnowledgeChunk.java`, usado por ambos servicios |
| `RetrievedContext` | `backend/.../model/` | `services/knowledge-backend/.../model/` (sin cambio de paquete — es interno de ese servicio, nunca viajó por el contrato §1/§2) |
| `SearchQuery` | `mcp-knowledge-server/.../model/` | `services/knowledge-retrieval-service/.../model/` (interno, nunca expuesto a clientes MCP — ver su propio Javadoc) |
| `QuestionRequest`/`AnswerResponse` | `backend/.../model/` | `services/knowledge-backend/.../model/` |
| `SearchKnowledgeRequest`/`SearchKnowledgeResponse` | `mcp-knowledge-server/.../web/` | `services/knowledge-retrieval-service/.../web/` |

El paquete Java del servicio de retrieval también cambió: `com.meetingknowledge.mcp` →
`com.meetingknowledge.retrieval` (el servicio se renombró de `mcp-knowledge-server` a
`knowledge-retrieval-service` porque nunca habló el protocolo MCP real — ver
`services/knowledge-retrieval-service/README.md`). El contrato §2 (`POST /tools/search_knowledge`)
sigue en la misma ruta HTTP, sin cambios.

Desde este refactor también existe `mcp/knowledge-mcp/` — un adaptador MCP real (stdio) que llama
al mismo contrato §2, en paralelo al camino `web-app → backend` de arriba. No es parte de este
contrato congelado; es un cliente más de él.
