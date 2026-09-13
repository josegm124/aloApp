# mailchimp-mcp

Two explicit, mutually exclusive modes, selected by `ALOAPP_MODE`:

- **`local` (default, unchanged)** — a thin translator between MCP tool calls and
  [`mailchimp-service`](../../services/mailchimp-service) running locally (`http://localhost:8080`
  by default).
- **`saas` (production)** — calls the deployed aloApp API over HTTPS via the shared
  [`../shared`](../shared) auth/client module (Stage 1). Only `export_all_campaigns`/
  `export_single_campaign`/`import_contacts_from_file` are backed by a real SaaS Lambda route
  today — `check_configuration` and the automation-workflow tools still point at the local-shaped
  path in both modes (a pre-existing gap, unchanged by Stage 1; they will fail against the real
  API Gateway if called in saas mode until a Lambda equivalent exists).

Runs over stdio, started and stopped by the MCP host itself.

This server never talks to Lusha or to `lusha-mcp`. See [`import_contacts_from_file`](#tools)
below for how the old combined "search and import" flow now works as two MCP calls.

## Setup

```bash
cd mcp/mailchimp-mcp
npm install
```

**Local mode** — add to `claude_desktop_config.json` (macOS:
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

**SaaS mode:**

```json
{
  "mcpServers": {
    "mailchimp": {
      "command": "node",
      "args": ["/absolute/path/to/aloApp/mcp/mailchimp-mcp/index.js"],
      "env": {
        "ALOAPP_MODE": "saas",
        "ALOAPP_SESSION_ID": "claude-mailchimp-main",
        "ALOAPP_API_BASE_URL": "https://your-api-id.execute-api.us-east-1.amazonaws.com/prod",
        "ALOAPP_ACCESS_TOKEN": "<a valid aloApp access JWT for the signed-in user>",
        "ALOAPP_REFRESH_TOKEN": "<fresh Mailchimp-MCP-only login family A refresh token>"
      }
    }
  }
}
```

Restart the MCP host after editing that file. `ALOAPP_REFRESH_TOKEN` bootstraps an independent
login family owned by this configuration; never reuse a Gmail/Lusha refresh token here.
Multiple Mailchimp configurations need distinct session IDs and independent families.
A valid cache wins over bootstrap and allows restart without either bootstrap token.
For reauthentication, obtain a fresh login family and configure a new session ID.
See [`../shared/README.md`](../shared/README.md) for rotation, failure handling and persistence.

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

Local mode:
- `MAILCHIMP_API_BASE_URL` (default `http://localhost:8080`)
- `MAILCHIMP_API_JAR` (default `../../services/mailchimp-service/target/mailchimp-service-1.0.0.jar` relative to this file)
- `PROSPECT_JAVA_BIN` (default `~/.sdkman/candidates/java/current/bin/java`)

SaaS mode (`ALOAPP_MODE=saas`):
- `ALOAPP_API_BASE_URL` (required)
- `ALOAPP_SESSION_ID` (defaults to `mailchimp`; explicit distinct ID for multiple instances)
- `ALOAPP_ACCESS_TOKEN` (optional — may be stale, the first call refreshes it if so)
- `ALOAPP_REFRESH_TOKEN` (independent-family bootstrap only; optional with a valid cache)

## Tests

```bash
npm test
```

Runs Node's built-in test runner (`node --test`) — no build step, no external test framework, no
network access needed.
