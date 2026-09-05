# lusha-mcp

Thin adapter: translates MCP tool calls from Claude Desktop into HTTP calls against
[`lusha-service`](../../services/lusha-service) (`http://localhost:8081` by default). Runs over
stdio, started and stopped by Claude Desktop itself.

This server never talks to Mailchimp or to `mailchimp-mcp`. See
[`lusha_search_prospects`](#tools) below for how the old combined "search and import" flow now
works as two MCP calls.

## Setup

```bash
cd mcp/lusha-mcp
npm install
```

Add to `claude_desktop_config.json` (macOS:
`~/Library/Application Support/Claude/claude_desktop_config.json`):

```json
{
  "mcpServers": {
    "lusha": {
      "command": "node",
      "args": ["/absolute/path/to/aloApp/mcp/lusha-mcp/index.js"]
    }
  }
}
```

Restart Claude Desktop after editing that file.

## Tools

- **`ensure_api_running`** — call this first. Checks `GET /api/v1/system/health`; if the API
  isn't up, launches `services/lusha-service/target/lusha-service-1.0.0.jar` as a detached
  background process (logs to `mcp/lusha-mcp/logs/api.log`) and waits up to 60s. The jar must
  already be built (`mvn -pl services/lusha-service -am install` from the repo root).
- **`check_configuration`** — reports whether the Lusha credential is registered.
- **`lusha_filter_values`** — free discovery of valid filter values (departments, seniority,
  countries, locations, existingDataPoints).
- **`lusha_search_prospects`** — **costs real Lusha credits.** Requires `confirmSpend: true`,
  and only after telling the user what will be searched and that it costs credits — refuses to
  run otherwise. Always set `maxRevealCredits` as a hard spend cap. Writes the result to an
  `.xlsx` file and returns `file.filePath`. **To add these contacts to Mailchimp**: this tool
  never contacts Mailchimp — take `file.filePath` from the result and pass it to
  `mailchimp-mcp`'s `import_contacts_from_file` tool. Together the two calls reproduce the old
  single-step `lusha-to-mailchimp` endpoint.

All file output lands under `~/Downloads/prospect-automation/`, exactly as when calling the API
directly.

## Env overrides

- `LUSHA_API_BASE_URL` (default `http://localhost:8081`)
- `LUSHA_API_JAR` (default `../../services/lusha-service/target/lusha-service-1.0.0.jar` relative to this file)
- `PROSPECT_JAVA_BIN` (default `~/.sdkman/candidates/java/current/bin/java`)
