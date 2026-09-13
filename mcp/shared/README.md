# Shared aloApp MCP sessions — Stage 1

All three SaaS adapters import the same API client and auth session. The session depends on
the replaceable SessionStore port; FileSessionStore is the V1 implementation. No new runtime
dependency or backend change is required.

## Ownership and bootstrap

One independently launched MCP configuration owns one independent F001 refresh-token family.
The same canonical aloApp user can have several families. Obtain a separate login session for
each independently refreshing configuration, outside the LLM conversation:

| Configuration | ALOAPP_SESSION_ID example | Independent login result |
|---|---|---|
| Mailchimp | claude-mailchimp-main | family A: R-A1 → R-A2 |
| Gmail | claude-gmail-main | family B: R-B1 → R-B2 |
| Lusha | claude-lusha-main | family C: R-C1 → R-C2 |

Sharing a refresh-token family between independent processes is INVALID / UNSUPPORTED.
Do not copy one ALOAPP_REFRESH_TOKEN into multiple adapters or run two owners for one session ID.
There is no cross-process lock or refresh coordinator. Opaque F001 tokens do not expose a
family identifier: the client cannot infer that two different tokens belong to the same family.
Independent login/bootstrap is an operator requirement, not a guarantee created by filenames.
F001 reuse detection remains authoritative and is never bypassed.

Environment:

- ALOAPP_API_BASE_URL: required remote HTTPS endpoint including its stage, e.g.
  https://your-api-id.execute-api.us-east-1.amazonaws.com/prod. No credentials/query/fragment.
- ALOAPP_SESSION_ID: non-secret configuration identity (1–128 letters, digits, hyphens or
  underscores). Defaults to the adapter name for one instance; use distinct explicit IDs
  for multiple instances of the same adapter. Keep it stable across ordinary restarts.
- ALOAPP_REFRESH_TOKEN: bootstrap only, from that configuration's independent login family.
  Optional once a valid cache exists.
- ALOAPP_ACCESS_TOKEN: optional bootstrap access token. Missing access triggers refresh on
  first use; an expired access token triggers refresh on the authorizer's 401.

## Cache identity, precedence and storage

The OS-user-owned root is:

- Linux: ~/.local/state/aloapp/ (or absolute XDG_STATE_HOME/aloapp/).
- macOS: ~/Library/Application Support/aloapp/.
- Windows: %LOCALAPPDATA%/aloapp/.

Below it: SHA-256(JSON([normalized endpoint, adapter name, session ID]))/session.json.
No raw token is present in the path. Different endpoints, adapters and configuration IDs have
different namespaces. The cache does not live in the repository or working directory.

A valid cached rotated token always wins over bootstrap environment values, even if those
environment values changed. R1 → refresh → R2 → restart with original R1 continues using R2.
Removing bootstrap environment variables after initial setup is supported.

FileSessionStore creates/tightens Unix directories to 0700 and files to 0600, rejects symlinked
session files/directories, and replaces state by exclusive temporary file → write → fsync →
close → rename. It fsyncs the containing directory on Unix. Windows uses the user's local
application-data directory and its inherited OS ACLs; Unix mode bits are not Windows ACLs.
Native macOS/Windows filesystem behavior has not been exercised in the Linux verification run.

Only version/status and current aloApp access/refresh tokens are persisted. Provider credentials
and arbitrary fields from the auth response are never saved. A future secure-store adapter can
implement load/save without changing the three MCP adapters.

## Rotation, failure and reauthentication

The shared client sends credentials only to configured aloApp product endpoints. HTTPS is
enforced and redirects are rejected, including refresh redirects. It does not retry a 403,
provider failure or network failure. On 401 it refreshes once and retries the product request
once. A second 401 surfaces as an HTTP error. Missing initial access uses its one refresh
before the first product request, with no second refresh if that request also returns 401.

Concurrent requests inside ONE process await one in-flight refresh promise. A generation check
also handles a delayed 401 from the old access token after another request already completed
rotation. This is exclusively in-process coordination.

Before submitting the single-use refresh token, the store durably replaces active state with a
token-free "refreshing" marker. After a valid response it atomically saves the rotated pair.
Malformed responses, rejected refresh, timeout, ambiguous transport failure or post-response disk
failure require reauthentication. This conservative behavior prevents replay when a server may
have consumed the token but the client could not save the replacement. A crash during refresh
also requires reauthentication; it does not retry the old token after restart.

An invalid session is persisted as a token-free "reauthentication_required" state. A corrupt,
unreadable, invalid or missing file inside an initialized namespace fails closed with
SESSION_REAUTHENTICATION_REQUIRED. Nothing automatically falls back to the original bootstrap.

Recovery: stop that configuration, obtain a NEW independent login family, choose a NEW
ALOAPP_SESSION_ID, and supply that new family's bootstrap pair. Do not just change the token
under an existing valid namespace: its cache deliberately retains precedence. Do not delete a
cache to force replay of an old bootstrap. Losing/deleting the entire state directory removes
local history; recovery must always use a fresh login, never a saved old token.

The unfinished legacy ~/.aloapp/mcp-session-<adapter>.json cache lacks environment binding.
Its presence blocks implicit bootstrap for the default session ID. Leave the legacy file intact
and recover using a fresh login and a new explicit session ID.

No auth token is logged or returned through tools. Shared-client responses redact reflected
auth values/fields; normalized backend errors otherwise retain their structured details.
SESSION_REAUTHENTICATION_REQUIRED reaches tools as an error, including Mailchimp background jobs.

## Verification

Run from the repository root after installing the three adapters' existing dependencies:

    npm test --prefix mcp/shared
    npm test --prefix mcp/lusha-mcp
    npm test --prefix mcp/mailchimp-mcp
    npm test --prefix mcp/gmail-mcp

Lusha's shared-auth integration suite drives all three real MCP adapters through the shared
client with mocked HTTPS responses. Session tests launch two successive real Node processes to
prove R1 → R2 → restart → R3. No live AWS/provider requests or Lusha credit spend are required.
