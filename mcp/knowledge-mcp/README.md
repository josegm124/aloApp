# knowledge-mcp

Thin adapter: translates MCP tool calls from an MCP client (e.g. Claude Desktop) into HTTP calls
against [`knowledge-retrieval-service`](../../services/knowledge-retrieval-service)
(`http://localhost:8081` by default). Runs over stdio, started and stopped by the MCP client
itself.

This is an **alternate path** into the knowledge base, alongside the human path
(`web-app -> knowledge-backend -> knowledge-retrieval-service`) - not a replacement for it. An
LLM client using this server gets raw retrieved chunks (no prompt building, no answer synthesis);
answering the question is left to that client's own model.

## Setup

```bash
cd mcp/knowledge-mcp
npm install
```

Build the jar this server launches (from the repo root):

```bash
mvn -pl services/knowledge-retrieval-service -am package -DskipTests
```

Add to your MCP client's config (e.g. `claude_desktop_config.json`):

```json
{
  "mcpServers": {
    "knowledge": {
      "command": "node",
      "args": ["/absolute/path/to/aloChatDue/mcp/knowledge-mcp/index.js"]
    }
  }
}
```

Restart the MCP client after editing that file.

## Tools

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

## Env overrides

- `KNOWLEDGE_API_BASE_URL` (default `http://localhost:8081`)
- `KNOWLEDGE_API_JAR` (default `../../services/knowledge-retrieval-service/target/knowledge-retrieval-service-0.1.0-SNAPSHOT.jar` relative to this file)
- `KNOWLEDGE_JAVA_BIN` (default `java` - must resolve to a JDK 21+; override if your system default `java` is older)
