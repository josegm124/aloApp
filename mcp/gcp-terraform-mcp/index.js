#!/usr/bin/env node
// MCP adapter for gcp-terraform-service (the GCP Terraform Infrastructure Gate). Production aloApp
// SaaS MCP ONLY - there is no local mode: this product has no provider credentials and no paired
// local REST service to start, it is a stateless, deterministic gate (catalog lookup + completeness/
// structural validation) over common-gcp-terraform, same shape as gmail-mcp's own "SaaS-only, no
// local mode" adapter. This server always calls the remote HTTPS aloApp API via the shared aloApp
// auth/client module (../shared/aloapp-api-client.js), which transparently refreshes the 15-minute
// access token and rotates the refresh token, surviving both a long session and a process restart.
//
// The three tools mirror a conversational flow, not independent one-shot calls:
//   1. get_supported_gcp_services       - call first, to learn what's in the V1 catalog.
//   2. validate_gcp_infrastructure_request - call repeatedly as the user's requirements firm up;
//      the backend is the sole authority on completeness (never assume a field is filled because
//      the model inferred a plausible value - only confirmedValues the user actually gave/approved
//      count).
//   3. validate_generated_terraform     - call once, after generating .tf file(s), before handing
//      them to the user - the one billable/metered call in this product (see that tool's own
//      description). A VALID result is required before delivering Terraform to the user; an
//      INVALID result must never be silently ignored.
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

/**
 * @param {object} opts
 * @param {object} opts.client - an object with a `call(method, path, body, timeoutMs)` method -
 *   normally the shared aloApp API client, injectable here for tests.
 */
export function createServer({ client } = {}) {
  const server = new McpServer({ name: "gcp-terraform-mcp", version: "1.0.0" });

  server.tool(
    "get_supported_gcp_services",
    "Returns the full V1 catalog of GCP services this gate supports - common requirements shared " +
      "by every service, plus each service's own requirement checklist (each field marked REQUIRED, " +
      "RECOMMENDED, or DERIVABLE) and the Terraform resource type(s) it expects to see generated. " +
      "Call this first, before offering to generate any GCP Terraform - never assume a service is " +
      "supported without checking here. A service the user asks for that is NOT in this catalog is " +
      "still fine to help with in plain Terraform knowledge, but validate_gcp_infrastructure_request " +
      "and validate_generated_terraform cannot check it - say so plainly instead of implying MCP " +
      "coverage that doesn't exist. Entitlement-gated, never usage-metered.",
    {},
    async () => {
      try {
        return toolText(await client.call("GET", "/gcp-terraform/services"));
      } catch (err) {
        return toolError(err);
      }
    },
  );

  server.tool(
    "validate_gcp_infrastructure_request",
    "The backend's completeness authority for a GCP infrastructure request - the ONLY source of " +
      "truth for whether enough information has been gathered to generate Terraform. Call this " +
      "repeatedly as the conversation progresses (it is cheap and never usage-metered): once when " +
      "you first detect which catalog service id(s) the user wants, and again every time the user " +
      "confirms a new value. Never decide completeness yourself from the catalog alone - REQUIRED " +
      "fields with no matching confirmedValues key are missing no matter how obvious the value " +
      "seems from context; only pass a key once the user has actually given or approved it. The " +
      "response's nextAction tells you what to do next: ASK_USER (ask about missingRequired), " +
      "CONFIRM_RECOMMENDED (ask about openRecommended, or let the user explicitly skip them), " +
      "GENERATE_TERRAFORM (everything needed is confirmed), or CONTINUE_WITHOUT_MCP_SUPPORT (one or " +
      "more detectedServices aren't in the V1 catalog - proceed with general Terraform knowledge for " +
      "those, and say so). derived values (DERIVABLE fields the backend computed, e.g. a zone from a " +
      "region) are informational - never ask the user to confirm them, and never overwrite them with " +
      "a guess of your own.",
    {
      intentSummary: z.string().optional().describe("Free-text summary of what the user wants - informational only, never parsed for values."),
      detectedServices: z
        .array(z.string())
        .optional()
        .describe("Catalog service ids (e.g. \"storage.bucket\") you believe are involved, from get_supported_gcp_services."),
      confirmedValues: z
        .record(z.string(), z.any())
        .optional()
        .describe("Requirement id -> value, only for values the user has explicitly given or approved. Never guessed."),
    },
    async ({ intentSummary, detectedServices, confirmedValues }) => {
      try {
        return toolText(
          await client.call("POST", "/gcp-terraform/validate-request", { intentSummary, detectedServices, confirmedValues }),
        );
      } catch (err) {
        return toolError(err);
      }
    },
  );

  server.tool(
    "validate_generated_terraform",
    "The final gate before handing generated .tf file(s) to the user - call this once, after " +
      "generating Terraform, passing the exact file contents. This is the ONE billable/metered call " +
      "in this product (it counts against the user's monthly GCP Terraform usage limit), unlike the " +
      "other two tools. It re-derives completeness independently from the catalog and the same " +
      "confirmedValues - it does NOT trust a self-reported checklist. status VALID (canDeliverToUser " +
      "true) means the files may be shown to the user; status INVALID means they must NOT be " +
      "delivered as-is - read errors, fix the Terraform (or gather the missing confirmedValues via " +
      "validate_gcp_infrastructure_request again) and retry. warnings are non-blocking notes (e.g. a " +
      "confirmed value referenced via a Terraform variable/local instead of appearing literally) - " +
      "safe to deliver despite them, but worth mentioning to the user.",
    {
      terraformFiles: z.record(z.string(), z.string()).describe("filename -> full file content, exactly as generated."),
      matchedServices: z.array(z.string()).describe("The catalog service ids this Terraform is meant to cover."),
      confirmedValues: z.record(z.string(), z.any()).describe("The same confirmedValues used for the completeness check."),
    },
    async ({ terraformFiles, matchedServices, confirmedValues }) => {
      try {
        return toolText(
          await client.call("POST", "/gcp-terraform/validate-terraform", { terraformFiles, matchedServices, confirmedValues }),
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
    serverName: "gcp-terraform",
    sessionId: process.env.ALOAPP_SESSION_ID ?? "gcp-terraform",
    apiBaseUrl,
    accessToken: process.env.ALOAPP_ACCESS_TOKEN,
    refreshToken,
  });
  const server = createServer({ client });

  const transport = new StdioServerTransport();
  await server.connect(transport);
}
