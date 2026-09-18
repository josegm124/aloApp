# creative-direction-mcp

**Creative Direction / Visual Prompt Gate** - the second of the two final new products added to
aloApp V1 before the freeze. A stateless, deterministic gate that completes a creative brief from a
catalog of abstract, general design principles per sector - it never creates images, never stores
prompts or briefs, and never calls an LLM itself. The calling LLM owns the entire conversation,
interpretation, image generation (via whatever tool it has), and the user's review/acceptance loop;
this gate only supplies structured creative-direction knowledge the LLM shouldn't have to improvise.

Thin adapter: translates MCP tool calls from Claude Desktop into HTTPS calls against the deployed
aloApp API (`creative-direction-service`'s one Lambda handler, behind API Gateway + the shared
TokenAuthorizer), via the shared [`../shared`](../shared) auth/client module - which transparently
refreshes the 15-minute access token and rotates the refresh token, surviving both a long session
and a process restart. Runs over stdio, started and stopped by Claude Desktop itself.

Like `gmail-mcp`/`gcp-terraform-mcp`, there is no local mode: this product has no provider
credentials of its own (nothing here generates an image) and no paired local REST service - it
always talks to the real deployed API over HTTPS.

## Setup

```bash
cd mcp/creative-direction-mcp
npm install
```

Add to `claude_desktop_config.json` (macOS:
`~/Library/Application Support/Claude/claude_desktop_config.json`):

```json
{
  "mcpServers": {
    "creative-direction": {
      "command": "node",
      "args": ["/absolute/path/to/aloApp/mcp/creative-direction-mcp/index.js"],
      "env": {
        "ALOAPP_SESSION_ID": "claude-creative-direction-main",
        "ALOAPP_API_BASE_URL": "https://your-api-id.execute-api.us-east-1.amazonaws.com/prod",
        "ALOAPP_ACCESS_TOKEN": "<a valid aloApp access JWT for the signed-in user>",
        "ALOAPP_REFRESH_TOKEN": "<fresh Creative-Direction-MCP-only login family refresh token>"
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

## The one tool: `get_creative_framework`

Input: `sector` (`CYBERSECURITY | HEALTH | ART_CULTURE`, required), `channel`
(`LINKEDIN | INSTAGRAM | WEB`, required), `assetType` (`STATIC_IMAGE | CAROUSEL`, optional -
defaults to `STATIC_IMAGE`; use `CAROUSEL` only if the user explicitly asked for a carousel/
multi-frame format), `userExplicitChoices` (colors/fonts/style/other the user already decided,
optional), `contentIntent` (free-text summary, optional, informational only).

Output: `sector`/`channel`/`assetType` echoed back, `userChoicesToPreserve` (the exact
`userExplicitChoices` you sent, unchanged), `recommendedFramework` (the full sector+channel catalog
framework: palette, typography, composition, tone, spacing, contrast, etc.), `hardRules` /
`softRecommendations` (sector- and asset-type-specific), `requiredCapability` (always
`IMAGE_GENERATION_OR_DESIGN_TOOL` - never a specific vendor), and `capabilityFallback` - the
structured instruction for what to do if you don't have that capability (see below).

This is the one call in this product, and it is usage-metered (unlike GCP Terraform's non-metered
preview tools, there is no separate "cheap" route to keep free here).

## Two hard rules the response encodes but does not enforce for you

1. **The user's explicit choice always wins.** `recommendedFramework` is always the full catalog
   suggestion, regardless of what the user already specified - it is your job, not the backend's,
   to prefer `userChoicesToPreserve` over the matching catalog field when composing the actual
   brief. Never silently replace a user-given color/font/style with a catalog suggestion.
2. **A brand mentioned in content is not a visual-identity instruction.** If the user says
   "announce that we now implement Palo Alto," that brand name is part of the *message*, not a
   direction to adopt that brand's colors/typography/identity. This tool never reads
   `contentIntent` for anything beyond passing it through - there is no code path from free-text
   content to the returned framework, so a mentioned brand cannot leak into the creative direction.

## Capability check before generating anything

Before attempting to produce the actual image, check what image-generation/design capability you
actually have available (a tool, plugin, skill, or specialized MCP) - `requiredCapability` names
the *kind* of capability needed, never forcing a specific vendor. The backend itself never tries to
detect what tools you have - that stays entirely on your side, by design.

If you don't have a suitable one, `capabilityFallback` tells you exactly what to do instead of
leaving it to interpretation:

```json
{
  "requiredCapability": "IMAGE_GENERATION_OR_DESIGN_TOOL",
  "capabilityFallback": {
    "whenUnavailable": "INFORM_USER_AND_STOP_GENERATION",
    "allowFakeGeneration": false,
    "allowTextOnlySubstituteAsFinalAsset": false
  }
}
```

`whenUnavailable: INFORM_USER_AND_STOP_GENERATION` - tell the user plainly that a suitable tool is
needed, and stop there. `allowFakeGeneration: false` - never claim to have generated an image you
didn't. `allowTextOnlySubstituteAsFinalAsset: false` - a text description is never an acceptable
final deliverable in place of the actual visual asset, even as a stopgap.

## No mandatory final validation

Unlike the GCP Terraform Gate's `validate_generated_terraform`, there is no backend validation step
for the produced image - creative work can require multiple review rounds, and the user is the sole
authority on whether a result is acceptable. Keep iterating until the user explicitly accepts the
result; never declare an image "approved" on their behalf.

## Extensibility: adding a new sector

The V1 catalog
(`common/common-creative-direction/src/main/resources/creative-sectors-catalog.json`) is a plain,
editable JSON file - add a new entry under `sectors` with abstract, general design principles only
(never a specific brand's identity; see `common-creative-direction`'s own README for the exact
schema and the product spec's "no copiar marcas" rule). Channels (`LINKEDIN`/`INSTAGRAM`/`WEB`) and
asset types are a small, fixed, in-code registry - not part of this JSON catalog, since the product
spec only asks for sector extensibility.

## Env vars

- `ALOAPP_API_BASE_URL` (required) - the deployed aloApp API's base URL.
- `ALOAPP_SESSION_ID` - configuration identity; defaults to `creative-direction` for a single instance.
- `ALOAPP_ACCESS_TOKEN` - optional bootstrap access token.
- `ALOAPP_REFRESH_TOKEN` - independent-family bootstrap token; optional with a valid cache.
