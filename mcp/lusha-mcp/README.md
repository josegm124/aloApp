# lusha-mcp

Two explicit, mutually exclusive modes, selected by `ALOAPP_MODE`:

- **`local` (default, unchanged)** — a thin translator between MCP tool calls and
  [`lusha-service`](../../services/lusha-service) running locally (`http://localhost:8081` by
  default). This is the original one-shot search+reveal+xlsx-export flow — still useful, still
  here, untouched by Stage 1.
- **`saas` (production)** — calls the deployed aloApp API over HTTPS via the shared
  [`../shared`](../shared) auth/client module. Exposes exactly four granular tools
  (`search_contacts`, `get_credit_usage`, `quote_contact_reveal`, `reveal_contacts`) mapping 1:1
  to the F005 backend routes. Never calls Lusha directly, never holds a Lusha API key, never
  spawns a process, never touches `localhost`, and never touches Workspace Tables. Never
  calculates a Lusha price itself — every number (`estimatedCredits`, `creditsAvailable`,
  `creditsCharged`, `creditScope`, every structured error code) comes straight from aloApp's
  backend, passed through unchanged. `reveal_contacts` is never called automatically after
  `quote_contact_reveal` — that decision always needs the user's explicit go-ahead.

Runs over stdio, started and stopped by the MCP host itself.

This server never talks to Mailchimp or to `mailchimp-mcp`. In local mode, see
[`lusha_search_prospects`](#local-mode-tools) for how the old combined "search and import" flow
works as two MCP calls.

## Setup

```bash
cd mcp/lusha-mcp
npm install
```

**Local mode** — add to `claude_desktop_config.json` (macOS:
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

**SaaS mode:**

```json
{
  "mcpServers": {
    "lusha": {
      "command": "node",
      "args": ["/absolute/path/to/aloApp/mcp/lusha-mcp/index.js"],
      "env": {
        "ALOAPP_MODE": "saas",
        "ALOAPP_SESSION_ID": "claude-lusha-main",
        "ALOAPP_API_BASE_URL": "https://your-api-id.execute-api.us-east-1.amazonaws.com/prod",
        "ALOAPP_ACCESS_TOKEN": "<a valid aloApp access JWT for the signed-in user>",
        "ALOAPP_REFRESH_TOKEN": "<fresh Lusha-MCP-only login family C refresh token>"
      }
    }
  }
}
```

Restart the MCP host after editing that file. See [`../shared/README.md`](../shared/README.md)
for exactly how the access/refresh token pair is kept valid across a 15-minute access-token expiry
and across this process being restarted.

Each independently launched configuration owns an independent F001 login/token family. Never
reuse the Mailchimp/Gmail refresh token here. Multiple Lusha configurations need distinct
`ALOAPP_SESSION_ID` values and independent families. A valid cache always wins over bootstrap
tokens. For reauthentication use a fresh login family and a new session ID; never replay the
original bootstrap after rotation. Sharing a family between processes is invalid configuration.

## Local-mode tools

- **`ensure_api_running`** — call this first. Checks `GET /api/v1/system/health`; if the API
  isn't up, launches `services/lusha-service/target/lusha-service-1.0.0.jar` as a detached
  background process (logs to `mcp/lusha-mcp/logs/api.log`) and waits up to 60s. The jar must
  already be built (`mvn -pl services/lusha-service -am install` from the repo root). Not
  available at all when `ALOAPP_MODE=saas`.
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

## SaaS-mode tools

- **`search_contacts`** — searches Lusha for contacts matching the given filters. Returns
  preview-style data only, plus each contact's `canReveal` breakdown (which fields could be
  unlocked and their per-field credit cost). Search may itself cost Lusha credits — the
  response's `providerUsage.creditsCharged` reports what this specific call actually cost.
- **`get_credit_usage`** — reads the current Lusha provider credit balance/plan. Not metered
  against aloApp's own usage quota.
- **`quote_contact_reveal`** — estimates the cost of revealing specific fields for specific
  contacts. Never performs a reveal, never spends a credit. Requires the exact `canReveal` array
  a prior `search_contacts` call returned for each contact.
- **`reveal_contacts`** — **spends real Lusha credits.** Requires `confirmSpend: true` (only
  after the user has seen and approved a `quote_contact_reveal` estimate) and `maxCredits` set to
  exactly what was approved. aloApp refuses to run without confirmation
  (`CREDIT_CONFIRMATION_REQUIRED`), refuses to exceed `maxCredits`
  (`CREDIT_COST_CHANGED`), and refuses if the provider's own credit balance is insufficient
  (`PROVIDER_CREDITS_EXHAUSTED`) — all enforced by aloApp's backend, never by this MCP.

## Env overrides

Local mode:
- `LUSHA_API_BASE_URL` (default `http://localhost:8081`)
- `LUSHA_API_JAR` (default `../../services/lusha-service/target/lusha-service-1.0.0.jar` relative to this file)
- `PROSPECT_JAVA_BIN` (default `~/.sdkman/candidates/java/current/bin/java`)

SaaS mode (`ALOAPP_MODE=saas`):
- `ALOAPP_API_BASE_URL` (required)
- `ALOAPP_SESSION_ID` (defaults to `lusha`; explicit distinct ID for multiple instances)
- `ALOAPP_ACCESS_TOKEN` (optional — may be stale, the first call refreshes it if so)
- `ALOAPP_REFRESH_TOKEN` (independent-family bootstrap only; optional with a valid cache)

## Tests

```bash
npm test
```

Runs Node's built-in test runner (`node --test`) against `index.test.js` and
`shared-auth.integration.test.js` (all three adapters) — no build step, no
external test framework, no network access needed (the aloApp API is mocked).
