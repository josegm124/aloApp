# gcp-terraform-mcp

**GCP Terraform Infrastructure Gate** - one of the two final new products added to aloApp V1 before
the freeze. A stateless, deterministic backend gate over a catalog of supported GCP services: it
never calls GCP, never generates Terraform itself, and never persists anything - it only tells the
calling LLM (a) what services/fields the V1 catalog supports and (b) whether a given request is
complete enough, or a given generated `.tf` file is structurally sound enough, to hand to the user.
The LLM does the actual reasoning and Terraform authoring; this gate is the backend authority on
completeness and validity, per the product's own "the backend decides, never the LLM" design.

Thin adapter: translates MCP tool calls from Claude Desktop into HTTPS calls against the deployed
aloApp API (`gcp-terraform-service`'s Lambda handlers, behind API Gateway + the shared
TokenAuthorizer), via the shared [`../shared`](../shared) auth/client module - which transparently
refreshes the 15-minute access token and rotates the refresh token, surviving both a long session
and a process restart. Runs over stdio, started and stopped by Claude Desktop itself.

Like `gmail-mcp`, there is no local mode and no `ensure_api_running`: this product has no provider
credentials of its own (nothing calls GCP) and no paired local REST service to start - it always
talks to the real deployed API over HTTPS.

## Setup

```bash
cd mcp/gcp-terraform-mcp
npm install
```

Add to `claude_desktop_config.json` (macOS:
`~/Library/Application Support/Claude/claude_desktop_config.json`):

```json
{
  "mcpServers": {
    "gcp-terraform": {
      "command": "node",
      "args": ["/absolute/path/to/aloApp/mcp/gcp-terraform-mcp/index.js"],
      "env": {
        "ALOAPP_SESSION_ID": "claude-gcp-terraform-main",
        "ALOAPP_API_BASE_URL": "https://your-api-id.execute-api.us-east-1.amazonaws.com/prod",
        "ALOAPP_ACCESS_TOKEN": "<a valid aloApp access JWT for the signed-in user>",
        "ALOAPP_REFRESH_TOKEN": "<fresh GCP-Terraform-MCP-only login family refresh token>"
      }
    }
  }
}
```

Restart Claude Desktop after editing that file. `ALOAPP_API_BASE_URL` is required.
`ALOAPP_REFRESH_TOKEN` is required only for first bootstrap; a valid rotated cache wins on restart.
`ALOAPP_ACCESS_TOKEN` is optional. Each independently launched configuration needs its own
login/token family and a stable session ID - never reuse another product's refresh token here. See
[`../shared/README.md`](../shared/README.md) for the full session/token mechanism.

## Conversational flow

1. **`get_supported_gcp_services`** - call first, to learn the V1 catalog: common requirements
   every service shares (`project_id`, `region`, `environment`, `naming_prefix`, ...) plus each
   service's own requirement checklist and expected Terraform resource type(s).
2. **`validate_gcp_infrastructure_request`** - call repeatedly as the user's requirements firm up.
   Never usage-metered, so it's safe to call on every turn of the conversation. Its response's
   `nextAction` drives what happens next:
   - `ASK_USER` - one or more `missingRequired` fields are still unconfirmed; ask the user.
   - `CONFIRM_RECOMMENDED` - every REQUIRED field is confirmed, but `openRecommended` fields
     haven't been addressed - ask, or let the user explicitly decide to skip them.
   - `GENERATE_TERRAFORM` - everything needed is confirmed; safe to generate `.tf` file(s).
   - `CONTINUE_WITHOUT_MCP_SUPPORT` - one or more `detectedServices` aren't in the V1 catalog;
     proceed with general Terraform knowledge for those and say so plainly - never imply MCP
     coverage that doesn't exist.

   `derived` values (fields the backend computed from other confirmed values, e.g. a compute zone
   from a region) are informational only - never ask the user to confirm them, never overwrite them.
3. **`validate_generated_terraform`** - call once, after generating `.tf` file(s), before showing
   them to the user. The only usage-metered call in this product - it counts against the user's
   monthly GCP Terraform limit, unlike the two tools above. `status: VALID` /
   `canDeliverToUser: true` means the files may be shown; `status: INVALID` means they must not be
   delivered as-is - read `errors`, fix the Terraform or gather the missing confirmed values again,
   and retry. `warnings` are non-blocking.

## Why only one call is metered

`validate_gcp_infrastructure_request` is called many times per single infrastructure request (once
per clarifying question), by the product's own conversational design - metering it would burn a
user's monthly quota on back-and-forth alone, before any Terraform is ever generated. Only
`validate_generated_terraform`, the actual deliverable gate, counts against the quota - mirroring
Lusha's own "preview/account-check routes are free, the business action is metered" convention.

## Extensibility: adding a new GCP service

The V1 catalog (`common/common-gcp-terraform/src/main/resources/gcp-services-catalog.json`) is a
plain, editable JSON file - add a new entry under `services` with an `id`, `category`, `label`,
`description`, `terraformResourceTypes`, and a `requirements` list (each field classified
`REQUIRED`, `RECOMMENDED`, or `DERIVABLE`; see `common-gcp-terraform`'s own README for the exact
schema and each classification's behavioral contract). No code change is needed for a straight
addition - only for a new `DERIVABLE` computation rule (`GcpDerivationRules` in
`common-gcp-terraform`).

## Env vars

- `ALOAPP_API_BASE_URL` (required) - the deployed aloApp API's base URL.
- `ALOAPP_SESSION_ID` - configuration identity; defaults to `gcp-terraform` for a single instance.
- `ALOAPP_ACCESS_TOKEN` - optional bootstrap access token.
- `ALOAPP_REFRESH_TOKEN` - independent-family bootstrap token; optional with a valid cache.
