#!/usr/bin/env node
// MCP adapter for creative-direction-service (the Creative Direction / Visual Prompt Gate).
// Production aloApp SaaS MCP ONLY - there is no local mode: this product has no provider
// credentials, never generates or stores an image or prompt, and has no paired local REST service
// to start - it is a stateless, deterministic completion of a creative brief from
// common-creative-direction's catalog, same "SaaS-only" shape as gmail-mcp/gcp-terraform-mcp. This
// server always calls the remote HTTPS aloApp API via the shared aloApp auth/client module
// (../shared/aloapp-api-client.js), which transparently refreshes the 15-minute access token and
// rotates the refresh token, surviving both a long session and a process restart.
//
// This gate does not create images. The calling LLM is responsible for: interpreting the user's
// intent, calling this tool to get a creative framework, checking what image-generation/design
// capability it actually has available (requiredCapability in the response names the kind of
// capability needed, never a specific vendor/tool), generating or arranging for the asset with
// whatever tool it has, iterating with the user, and getting the user's explicit final acceptance -
// there is no backend validation step for the image itself (unlike the GCP Terraform Gate's
// validate_generated_terraform), because the user is the sole authority on a creative result.
//
// Server construction is factored into createServer() so tests can drive the real McpServer over
// an in-memory transport (see index.test.js) without spawning a process or touching stdio - the
// bottom of this file only calls it and connects stdio when run directly (`node index.js`), not
// when imported.

import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import { z } from "zod";
import { pathToFileURL } from "node:url";
import { createAloAppApiClient } from "../shared/aloapp-api-client.js";

function toolText(value) {
  return { content: [{ type: "text", text: typeof value === "string" ? value : JSON.stringify(value, null, 2) }] };
}

function toolError(err) {
  const body = err && err.body ? err.body : { message: err?.message ?? String(err) };
  return { content: [{ type: "text", text: JSON.stringify(body, null, 2) }], isError: true };
}

const userExplicitChoicesSchema = z
  .object({
    colors: z.array(z.string()).optional().describe("Exact colors the user specified. Preserve these verbatim - never replace with a catalog suggestion."),
    fonts: z.array(z.string()).optional().describe("Exact typography the user specified. Preserve verbatim."),
    style: z.string().optional().describe("Any explicit style direction the user gave (free text). Preserve verbatim."),
    other: z.record(z.string(), z.any()).optional().describe("Any other explicit decision the user made that doesn't fit the fields above."),
  })
  .optional()
  .describe("Everything the user explicitly decided - never invented or inferred by you. Omit a field entirely if the user didn't specify it.");

/**
 * @param {object} opts
 * @param {object} opts.client - an object with a `call(method, path, body, timeoutMs)` method -
 *   normally the shared aloApp API client, injectable here for tests.
 */
export function createServer({ client } = {}) {
  const server = new McpServer({ name: "creative-direction-mcp", version: "1.0.0" });

  server.tool(
    "get_creative_framework",
    "Returns a technical creative-direction framework for one asset (sector + channel + asset " +
      "type) - abstract, general design principles (palette, typography, composition, tone, etc.), " +
      "never a specific existing brand's identity. This response is NOT written for the end user - " +
      "reinterpret it into a proper creative brief before saying anything to them. Hard rules: (1) " +
      "the user's own explicit choices (userExplicitChoices) ALWAYS win over anything in the " +
      "returned recommendedFramework for the same concern - use the response's userChoicesToPreserve " +
      "as the override layer, never silently replace a user's stated color/font/style with a " +
      "catalog suggestion; (2) a brand/technology mentioned in the user's content intent (e.g. " +
      "'announce that we now use Palo Alto') is part of the message, not a visual-identity " +
      "instruction - never let it change the palette/typography/tone you propose. Before attempting " +
      "to produce the actual image, check what image-generation or design capability you actually " +
      "have available (a tool, plugin, skill, or specialized MCP) - the response's " +
      "requiredCapability names the kind of capability needed (never a specific vendor), and " +
      "capabilityFallback tells you exactly what to do if you don't have one: " +
      "whenUnavailable=INFORM_USER_AND_STOP_GENERATION means tell the user plainly that a suitable " +
      "tool/capability is needed and stop there; allowFakeGeneration=false and " +
      "allowTextOnlySubstituteAsFinalAsset=false mean you must never claim to have generated an " +
      "image you didn't, and a text description is never an acceptable final deliverable in place " +
      "of the actual visual asset. There is no mandatory " +
      "final validation call for the produced image in this product - the user's own acceptance is " +
      "the only authority; keep iterating until they explicitly accept the result.",
    {
      sector: z.enum(["CYBERSECURITY", "HEALTH", "ART_CULTURE"]).describe("Which V1 sector's catalog to draw the framework from."),
      channel: z.enum(["LINKEDIN", "INSTAGRAM", "WEB"]).describe("Which V1 channel to tailor composition/tone notes for."),
      assetType: z
        .enum(["STATIC_IMAGE", "CAROUSEL"])
        .optional()
        .describe("Defaults to STATIC_IMAGE. Use CAROUSEL only if the user explicitly asked for a carousel/multi-frame format."),
      userExplicitChoices: userExplicitChoicesSchema,
      contentIntent: z
        .string()
        .optional()
        .describe(
          "Free-text summary of what the asset should communicate - passed through for context only. " +
            "A brand/technology named here is content, not a visual-identity instruction (see hard rule above).",
        ),
    },
    async ({ sector, channel, assetType, userExplicitChoices, contentIntent }) => {
      try {
        return toolText(
          await client.call("POST", "/creative-direction/framework", { sector, channel, assetType, userExplicitChoices, contentIntent }),
        );
      } catch (err) {
        return toolError(err);
      }
    },
  );

  return server;
}

// ---------------------------------------------------------------------------
// Entry point - only runs when this file is executed directly (`node index.js`), never on import.
// ---------------------------------------------------------------------------

const isMain = process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href;
if (isMain) {
  const apiBaseUrl = process.env.ALOAPP_API_BASE_URL;
  const refreshToken = process.env.ALOAPP_REFRESH_TOKEN;
  if (!apiBaseUrl) {
    console.error("ALOAPP_API_BASE_URL is required (the deployed aloApp API, e.g. https://xyz.execute-api.us-east-1.amazonaws.com/prod).");
    process.exit(1);
  }

  const client = createAloAppApiClient({
    serverName: "creative-direction",
    sessionId: process.env.ALOAPP_SESSION_ID ?? "creative-direction",
    apiBaseUrl,
    accessToken: process.env.ALOAPP_ACCESS_TOKEN,
    refreshToken,
  });
  const server = createServer({ client });

  const transport = new StdioServerTransport();
  await server.connect(transport);
}
