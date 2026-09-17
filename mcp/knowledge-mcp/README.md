# knowledge-mcp

Two explicit, mutually exclusive modes, selected by `ALOAPP_MODE` (same pattern as
`mailchimp-mcp`/`lusha-mcp`) — **these are two unrelated products, not two ways to reach the same
data:**

- **`local` (default, unchanged)** — a thin translator between MCP tool calls and
  [`knowledge-retrieval-service`](../../services/knowledge-retrieval-service)
  (`http://localhost:8081` by default). This is an **alternate path** into the OLD, local,
  single-tenant knowledge base (the Finkok manual demo, `docs/knowledge/current-rag-discovery.md`),
  alongside the human path (`web-app -> knowledge-backend -> knowledge-retrieval-service`) - not a
  replacement for it. It never goes through `knowledge-backend`. An LLM client using this mode gets
  raw retrieved chunks (no prompt building, no answer synthesis) - answering the question is left
  to that client's own model.
- **`saas` (production)** — calls the deployed aloApp API over HTTPS via the shared
  [`../shared`](../shared) auth/client module. This is the **SaaS-native Meeting Knowledge
  Assistant V1 product** (`common-meeting`/`services/meeting-service`, a different, newer
  implementation, not this same knowledge base): each user's own private, tenant-isolated
  documents, never the shared local Finkok index. This mode's tools also do full retrieval +
  LLM-generated-answer synthesis (unlike `local` mode's raw-chunks-only `search_knowledge`), since
  it calls Meeting's own `/meeting/ask` route rather than a bare retrieval endpoint.

Runs over stdio, started and stopped by the MCP client itself either way.

## Setup

```bash
cd mcp/knowledge-mcp
npm install
```

**Local mode** — build the jar this server launches (from the repo root), then add to your MCP
client's config (e.g. `claude_desktop_config.json`):

```bash
mvn -pl services/knowledge-retrieval-service -am package -DskipTests
```

```json
{
  "mcpServers": {
    "knowledge": {
      "command": "node",
      "args": ["/absolute/path/to/aloApp/mcp/knowledge-mcp/index.js"]
    }
  }
}
```

**SaaS mode** (talks to Meeting V1, not `knowledge-retrieval-service` — no local jar needed):

```json
{
  "mcpServers": {
    "knowledge": {
      "command": "node",
      "args": ["/absolute/path/to/aloApp/mcp/knowledge-mcp/index.js"],
      "env": {
        "ALOAPP_MODE": "saas",
        "ALOAPP_SESSION_ID": "claude-meeting-main",
        "ALOAPP_API_BASE_URL": "https://your-api-id.execute-api.us-east-1.amazonaws.com/prod",
        "ALOAPP_ACCESS_TOKEN": "<a valid aloApp access JWT for the signed-in user>",
        "ALOAPP_REFRESH_TOKEN": "<fresh Meeting-MCP-only login family refresh token>"
      }
    }
  }
}
```

Restart the MCP client after editing that file. See [`../shared/README.md`](../shared/README.md)
for rotation, failure handling, and persistence of the saas-mode session.

## Tools

Local mode:
- **`ensure_api_running`** - call this first. Checks `GET /system/health`; if the API isn't up,
  launches `services/knowledge-retrieval-service/target/knowledge-retrieval-service-0.1.0-SNAPSHOT.jar`
  as a detached background process (logs to `mcp/knowledge-mcp/logs/api.log`) and waits up to 60s.
  The jar must already be built (see Setup above). Note this only starts
  knowledge-retrieval-service itself - OpenSearch and embedding-service (docs/local-run.md) must
  already be running, or search_knowledge will fail.
- **`check_configuration`** - reports whether the OpenSearch credential is registered, without
  exposing its value.
- **`search_knowledge`** - free, read-only semantic search over the knowledge base. Returns
  chunks with `score`/`source`/`document`/`metadata`, exactly the frozen `search_knowledge`
  contract (`docs/contracts.md`).

SaaS mode (Meeting V1 - §13 in `EPCC_PLAN.md`: upload/list/status/delete/ask only, no separate
chat-thread UI):
- **`upload_document`** - uploads a local `.txt`/`.md`/`.docx`/`.pdf` file as a new, private
  document (tenant-isolated by userId). Free; orchestrates a presigned-URL upload, the file bytes
  never pass through the MCP call itself. Ingestion then runs asynchronously - poll
  `get_document_status` until `READY` before asking about it.
- **`list_documents`** - lists the caller's own documents only. Free.
- **`get_document_status`** - one document's ingestion status by id. Free.
- **`delete_document`** - permanently deletes one of the caller's own documents (original file +
  every indexed chunk + the record). Cannot target another user's document - returns
  `DOCUMENT_NOT_FOUND` either way, never confirms it belongs to someone else. Free, irreversible.
- **`ask`** - asks a question against the caller's own `READY` documents only, always filtered by
  the authenticated userId. Spends one metered Meeting execution (200/month) only if the question
  actually reaches the LLM - a failure before that (auth/entitlement/quota/retrieval) is never
  billed.

## Env overrides

Local mode:
- `KNOWLEDGE_API_BASE_URL` (default `http://localhost:8081`)
- `KNOWLEDGE_API_JAR` (default `../../services/knowledge-retrieval-service/target/knowledge-retrieval-service-0.1.0-SNAPSHOT.jar` relative to this file)
- `KNOWLEDGE_JAVA_BIN` (default `java` - must resolve to a JDK 21+; override if your system default `java` is older)

SaaS mode (`ALOAPP_MODE=saas`):
- `ALOAPP_API_BASE_URL` (required)
- `ALOAPP_SESSION_ID` (defaults to `knowledge`; explicit distinct ID for multiple instances)
- `ALOAPP_ACCESS_TOKEN` (optional - may be stale, the first call refreshes it if so)
- `ALOAPP_REFRESH_TOKEN` (independent-family bootstrap only; optional with a valid cache)
