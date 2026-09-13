# gmail-mcp

**This is the aloApp SaaS Gmail product.** It is unrelated to
[`mcp/email-mcp`](../email-mcp) (Python) - that one stays a separate, local/personal utility
(GNOME Keyring, hardcoded accounts) and this feature does not modify or depend on it. Do not
confuse the two; use this one for anything SaaS/production.

Thin adapter: translates MCP tool calls from Claude Desktop into HTTPS calls against the deployed
aloApp API (`gmail-service`'s Lambda handlers, behind API Gateway + the shared TokenAuthorizer),
via the shared [`../shared`](../shared) auth/client module (Stage 1) - which transparently
refreshes the 15-minute access token and rotates the refresh token, surviving both a long session
and a process restart. Runs over stdio, started and stopped by Claude Desktop itself. Read-only in
V1 - no send, reply, forward, delete, or label mutation.

Unlike `mailchimp-mcp`/`lusha-mcp`, there is no local mode and no `ensure_api_running`: Gmail never
had a working local Node/Java path before this feature, so this server always talks to the real
deployed API over HTTPS. It never calls the Gmail API directly, never touches GNOME Keyring, and
never spawns a local process.

## Setup

```bash
cd mcp/gmail-mcp
npm install
```

Add to `claude_desktop_config.json` (macOS:
`~/Library/Application Support/Claude/claude_desktop_config.json`):

```json
{
  "mcpServers": {
    "gmail": {
      "command": "node",
      "args": ["/absolute/path/to/aloApp/mcp/gmail-mcp/index.js"],
      "env": {
        "ALOAPP_SESSION_ID": "claude-gmail-main",
        "ALOAPP_API_BASE_URL": "https://your-api-id.execute-api.us-east-1.amazonaws.com/prod",
        "ALOAPP_ACCESS_TOKEN": "<a valid aloApp access JWT for the signed-in user>",
        "ALOAPP_REFRESH_TOKEN": "<fresh Gmail-MCP-only login family B refresh token>"
      }
    }
  }
}
```

Restart Claude Desktop after editing that file. `ALOAPP_API_BASE_URL` is required.
`ALOAPP_REFRESH_TOKEN` is required only for first bootstrap; a valid rotated cache wins on
restart and works without bootstrap environment tokens. `ALOAPP_ACCESS_TOKEN` is optional.
Each independently launched configuration needs its own login/token family and a stable session
ID. Never reuse Mailchimp's or Lusha's refresh token here. Multiple Gmail MCP instances need
different session IDs and independent families. For reauthentication, use a new login family
and a new session ID, as described in the shared README.
`ALOAPP_REFRESH_TOKEN` is new as of Stage 1 - see [`../shared/README.md`](../shared/README.md) for
why a static access token alone used to stop working after 15 minutes, and how this is now
handled.

## Tools

- **`list_connected_accounts`** - every Gmail account the user has connected, including one that
  needs reconnecting.
- **`connect_gmail_account`** - starts the Google OAuth connect flow; returns a URL for the user to
  open in their own browser. The redirect back to aloApp finishes the connection automatically -
  nothing else to call.
- **`disconnect_gmail_account`** - removes one connected account; every other connection is
  unaffected.
- **`list_emails`** / **`search_emails`** - read-only, newest first, across one or all connected
  accounts. `search_emails` supports structured filters (date range, sender, recipient, subject,
  keywords, unread).
- **`get_email`** - one message's full body, labels, and attachment metadata (not attachment
  content) by `messageId`.

An expired Google access token is refreshed transparently server-side - these tools never manage
Google OAuth refresh themselves. A revoked/invalid refresh token surfaces as a structured
`GMAIL_REAUTHORIZATION_REQUIRED` error asking the user to reconnect via `connect_gmail_account`.

## Env vars

- `ALOAPP_API_BASE_URL` (required) - the deployed aloApp API's base URL.
- `ALOAPP_SESSION_ID` - configuration identity; defaults to `gmail` for a single instance.
- `ALOAPP_ACCESS_TOKEN` - optional bootstrap access token.
- `ALOAPP_REFRESH_TOKEN` - independent-family bootstrap token; optional with a valid cache.
