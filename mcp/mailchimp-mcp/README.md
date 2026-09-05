# mailchimp-mcp

Thin adapter: translates MCP tool calls from Claude Desktop into HTTP calls against
[`mailchimp-service`](../../services/mailchimp-service) (`http://localhost:8080` by default).
Runs over stdio, started and stopped by Claude Desktop itself.

This server never talks to Lusha or to `lusha-mcp`. See [`import_contacts_from_file`](#tools)
below for how the old combined "search and import" flow now works as two MCP calls.

## Setup

```bash
cd mcp/mailchimp-mcp
npm install
```

Add to `claude_desktop_config.json` (macOS:
`~/Library/Application Support/Claude/claude_desktop_config.json`):

```json
{
  "mcpServers": {
    "mailchimp": {
      "command": "node",
      "args": ["/absolute/path/to/aloApp/mcp/mailchimp-mcp/index.js"]
    }
  }
}
```

Restart Claude Desktop after editing that file.

## Tools

- **`ensure_api_running`** — call this first. Checks `GET /api/v1/system/health`; if the API
  isn't up, launches `services/mailchimp-service/target/mailchimp-service-1.0.0.jar` as a
  detached background process (logs to `mcp/mailchimp-mcp/logs/api.log`) and waits up to 60s.
  The jar must already be built (`mvn -pl services/mailchimp-service -am install` from the repo
  root) — this does not build it.
- **`check_configuration`** — reports whether Mailchimp credentials are registered.
- **`export_all_campaigns`** runs as a background job (can take minutes for large accounts): it
  returns a `jobId` immediately; poll it with `check_job_status`. Job state lives only for this
  process's lifetime.
- **`export_single_campaign`**, **`list_automation_workflows`**, **`list_automation_emails`**,
  **`search_automations`**, **`export_automation_email`** — synchronous, free.
- **`import_contacts_from_file`** — loads a contacts `.xlsx` file already on disk into a
  Mailchimp audience and a new empty draft campaign, without contacting any other provider. Free,
  no `confirmSpend` needed. This is the second half of the old single-call "search Lusha and add
  to Mailchimp" flow: first call `lusha-mcp`'s `lusha_search_prospects`, then pass its result's
  `file.filePath` here.

All file output lands under `~/Downloads/prospect-automation/`, exactly as when calling the API
directly.

## Env overrides

- `MAILCHIMP_API_BASE_URL` (default `http://localhost:8080`)
- `MAILCHIMP_API_JAR` (default `../../services/mailchimp-service/target/mailchimp-service-1.0.0.jar` relative to this file)
- `PROSPECT_JAVA_BIN` (default `~/.sdkman/candidates/java/current/bin/java`)
