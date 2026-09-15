#!/usr/bin/env node
// MCP adapter for Lusha. Two explicit, mutually exclusive modes (Stage 1, mirroring F003's
// mailchimp-mcp pattern):
//
//   ALOAPP_MODE=local (default) - unchanged from before Stage 1. A thin translator between MCP
//     tool calls and lusha-service's local Spring Boot REST API (http://localhost:8081), which
//     ensure_api_running can start itself as a detached background process if it isn't already up.
//     This is the old one-shot search+reveal+xlsx-export flow - kept exactly as it was, since it
//     is still useful and nothing about it is broken.
//
//   ALOAPP_MODE=saas - production. Exposes exactly the four granular tools approved for Stage 1
//     (search_contacts, get_credit_usage, quote_contact_reveal, reveal_contacts), calling the real
//     F005 backend routes over HTTPS via the shared aloApp API client (../shared/aloapp-api-client.js)
//     - never Lusha directly, never a Lusha API key, never a spawned process, never localhost, and
//     never Workspace Tables/table_get_entities. The MCP never computes a Lusha price itself: every
//     tool just forwards args and relays the backend's response verbatim - estimatedCredits,
//     creditsAvailable, providerUsage, and every structured error code (CREDIT_CONFIRMATION_REQUIRED,
//     CREDIT_COST_CHANGED, PROVIDER_CREDITS_EXHAUSTED, ...) come from aloApp's backend, not from
//     this file. Do NOT add a combined search+reveal tool or a quote+reveal wrapper - reveal_contacts
//     is never called automatically after quote_contact_reveal.
//
// Server construction is factored into createServer() so tests can drive the real McpServer over
// an in-memory transport (see index.test.js) without spawning a process or touching stdio - the
// bottom of this file only calls it and connects stdio when run directly (`node index.js`), not
// when imported.

import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import { z } from "zod";
import { spawn } from "node:child_process";
import { fileURLToPath, pathToFileURL } from "node:url";
import { dirname, join } from "node:path";
import { mkdirSync, openSync } from "node:fs";
import { createAloAppApiClient } from "../shared/aloapp-api-client.js";

const __dirname = dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = join(__dirname, "..", "..");

function toolText(value) {
  return { content: [{ type: "text", text: typeof value === "string" ? value : JSON.stringify(value, null, 2) }] };
}

function toolError(err) {
  const body = err && err.body ? err.body : { message: err?.message ?? String(err) };
  return { content: [{ type: "text", text: JSON.stringify(body, null, 2) }], isError: true };
}

// ---------------------------------------------------------------------------
// Local-mode HTTP helper - unchanged from before Stage 1.
// ---------------------------------------------------------------------------

function buildLocalApiCall(apiBaseUrl) {
  return async function apiCall(method, path, body, timeoutMs = 30_000) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), timeoutMs);
    try {
      const res = await fetch(`${apiBaseUrl}${path}`, {
        method,
        headers: body !== undefined ? { "Content-Type": "application/json" } : undefined,
        body: body !== undefined ? JSON.stringify(body) : undefined,
        signal: controller.signal,
      });
      const text = await res.text();
      let data;
      try {
        data = text ? JSON.parse(text) : null;
      } catch {
        data = text;
      }
      if (!res.ok) {
        const err = new Error(`HTTP ${res.status} from ${path}`);
        err.status = res.status;
        err.body = data;
        throw err;
      }
      return data;
    } finally {
      clearTimeout(timer);
    }
  };
}

// ---------------------------------------------------------------------------
// Server construction
// ---------------------------------------------------------------------------

/**
 * @param {object} opts
 * @param {"local"|"saas"} opts.mode
 * @param {string} opts.localApiBaseUrl - local mode only.
 * @param {string} [opts.jarPath] - local mode only.
 * @param {string} [opts.javaBin] - local mode only.
 * @param {object} [opts.saasClient] - saas mode only; an object with a `call(method, path, body, timeoutMs)`
 *   method - normally the shared aloApp API client, injectable here for tests.
 */
export function createServer({ mode, localApiBaseUrl, jarPath, javaBin, saasClient } = {}) {
  const server = new McpServer({ name: "lusha-service", version: "1.0.0" });

  if (mode === "local") {
    const apiCall = buildLocalApiCall(localApiBaseUrl);

    async function isApiHealthy() {
      try {
        await apiCall("GET", "/api/v1/system/health", undefined, 2_000);
        return true;
      } catch {
        return false;
      }
    }

    server.tool(
      "ensure_api_running",
      "LOCAL DEVELOPMENT ONLY. Checks whether the local lusha-service API (localhost:8081 by " +
        "default) is up, and starts it (as a detached background process running the packaged jar) " +
        "if it is not. Call this FIRST, before any other tool in this server, since every other " +
        "tool depends on the API being reachable. Free — no external provider is contacted. Not " +
        "available at all when ALOAPP_MODE=saas.",
      {},
      async () => {
        if (await isApiHealthy()) {
          return toolText({ status: "already_running", apiBaseUrl: localApiBaseUrl });
        }

        const logDir = join(__dirname, "logs");
        mkdirSync(logDir, { recursive: true });
        const logFd = openSync(join(logDir, "api.log"), "a");

        const child = spawn(javaBin, ["-jar", jarPath], {
          detached: true,
          stdio: ["ignore", logFd, logFd],
        });
        child.unref();

        const deadline = Date.now() + 60_000;
        while (Date.now() < deadline) {
          await new Promise((r) => setTimeout(r, 1_500));
          if (await isApiHealthy()) {
            return toolText({ status: "started", apiBaseUrl: localApiBaseUrl, pid: child.pid });
          }
        }
        return toolError({
          message: "The API process was launched but did not become healthy within 60s. Check " + join(logDir, "api.log"),
        });
      },
    );

    server.tool(
      "check_configuration",
      "Reports whether the Lusha API key is registered in the macOS Keychain, without exposing its " +
        "value. Free. Call before a search if you are unsure the credential is set up.",
      {},
      async () => toolText(await apiCall("GET", "/api/v1/system/configuration")),
    );

    server.tool(
      "lusha_filter_values",
      "Lists the valid values Lusha accepts for one prospecting filter (departments, seniority, " +
        "existingDataPoints, countries, locations). Free discovery — call before a paid search to " +
        "validate filter values, especially 'seniority'.",
      {
        filterType: z.enum(["departments", "seniority", "existingDataPoints", "countries", "locations"]),
        query: z.string().optional().describe("Required for 'locations' (2-256 chars)."),
      },
      async ({ filterType, query }) => {
        const qs = query ? `?query=${encodeURIComponent(query)}` : "";
        return toolText(await apiCall("GET", `/api/v1/lusha/filters/${filterType}${qs}`, undefined, 15_000));
      },
    );

    server.tool(
      "lusha_search_prospects",
      "COSTS REAL MONEY. Searches Lusha for prospects and writes them to an .xlsx file under " +
        "~/Downloads/prospect-automation/lusha/. Searching bills per result; unlocking email/phone " +
        "(via `reveal`) bills again per contact per field. You MUST pass confirmSpend: true, and only " +
        "after telling the user what will be searched and that it costs credits — this tool refuses " +
        "to run otherwise. Always set maxRevealCredits as a hard spend cap.\n\n" +
        "TO ADD THESE CONTACTS TO MAILCHIMP: this tool only searches and writes a file — it never " +
        "contacts Mailchimp. Take this result's file.filePath and pass it to mailchimp-mcp's " +
        "import_contacts_from_file tool. Together the two calls reproduce the old single-step " +
        "'search and import' flow.",
      {
        confirmSpend: z.boolean().describe("Must be true. Confirms the user was told this spends Lusha credits."),
        filters: z.record(z.any()).describe("Lusha search filters, e.g. { departments: [...], seniority: [...], countries: [...] }."),
        reveal: z.array(z.string()).optional().describe("Fields to unlock, e.g. ['EMAILS','PHONES']. Leave empty unless contact details are needed."),
        deduplicateBy: z.enum(["EMAIL", "COMPANY", "DOMAIN", "PHONE", "NONE"]).optional(),
        maxResults: z.number().int().positive().optional(),
        maxRevealCredits: z.number().int().positive().describe("Hard cap on credits this call may spend."),
      },
      async ({ confirmSpend, ...body }) => {
        if (!confirmSpend) {
          return toolError({
            message:
              "Refused: confirmSpend must be true. Tell the user exactly what this search will look " +
              "for and that Lusha bills per result (and again per revealed field) before calling this again.",
          });
        }
        return toolText(await apiCall("POST", "/api/v1/lusha/prospects/export", body, 120_000));
      },
    );
  }

  if (mode === "saas") {
    const canRevealEntry = z.object({
      field: z.enum(["EMAILS", "PHONES"]),
      credits: z.number().int().nonnegative(),
    });
    const contactRevealSelection = z.object({
      contactId: z.string(),
      canReveal: z.array(canRevealEntry),
    });

    server.tool(
      "search_contacts",
      "Searches Lusha for contacts matching the given filters. Returns preview-style data only — " +
        "never an email or phone Lusha has not already revealed — plus each contact's canReveal " +
        "breakdown (which fields could be unlocked and their exact per-field credit cost for this " +
        "account). Search may itself consume Lusha credits depending on result volume; the " +
        "response's providerUsage.creditsCharged reports what THIS call actually cost, if anything " +
        "— never assume it was free. Keep each returned contact's canReveal array exactly as " +
        "returned: quote_contact_reveal and reveal_contacts both need it resent verbatim to " +
        "estimate/enforce cost for specific fields — this server never recomputes or remembers it " +
        "for you.",
      {
        jobTitles: z.array(z.string()).optional(),
        seniorities: z.array(z.string()).optional(),
        departments: z.array(z.string()).optional(),
        industries: z.array(z.string()).optional(),
        companyNames: z.array(z.string()).optional(),
        companyDomains: z.array(z.string()).optional(),
        countries: z.array(z.string()).optional(),
        companySizes: z.array(z.object({ min: z.number().int().optional(), max: z.number().int().optional() })).optional(),
        requiredDataPoints: z.array(z.string()).optional(),
        excludedCompanyDomains: z.array(z.string()).optional(),
        maxContactsPerCompany: z.number().int().positive().optional(),
        page: z.number().int().nonnegative().optional(),
        pageSize: z.number().int().positive().optional(),
      },
      async (args) => {
        try {
          return toolText(await saasClient.call("POST", "/lusha/search", args, 60_000));
        } catch (err) {
          return toolError(err);
        }
      },
    );

    server.tool(
      "export_prospects",
      "COSTS REAL MONEY. Searches Lusha for prospects and uploads the result to a private, " +
        "temporary S3 location — never returned to you directly, and never stored anywhere " +
        "permanent. Searching bills per result; unlocking email/phone (via `reveal`) bills again " +
        "per contact per field. You MUST pass confirmSpend: true, and only after telling the user " +
        "what will be searched and that it costs credits — this tool refuses to run otherwise. " +
        "Always set maxRevealCredits as a hard spend cap.\n\n" +
        "TO ADD THESE CONTACTS TO MAILCHIMP: this tool only searches and uploads — it never " +
        "contacts Mailchimp. Take this result's bucket and key and pass them as s3Bucket/s3Key to " +
        "mailchimp-mcp's import_contacts_from_file tool. Together the two calls reproduce the old " +
        "single-step 'search and import' flow. The uploaded object is deleted as soon as that " +
        "import reads it (or automatically within 24 hours regardless) — it is never a place to " +
        "leave data.",
      {
        confirmSpend: z.boolean().describe("Must be true. Confirms the user was told this search will spend Lusha credits."),
        jobTitles: z.array(z.string()).optional(),
        seniorities: z.array(z.string()).optional(),
        departments: z.array(z.string()).optional(),
        industries: z.array(z.string()).optional(),
        companyNames: z.array(z.string()).optional(),
        companyDomains: z.array(z.string()).optional(),
        countries: z.array(z.string()).optional(),
        companySizes: z.array(z.object({ min: z.number().int().optional(), max: z.number().int().optional() })).optional(),
        requiredDataPoints: z.array(z.string()).optional(),
        excludedCompanyDomains: z.array(z.string()).optional(),
        maxContactsPerCompany: z.number().int().positive().optional(),
        reveal: z.array(z.enum(["EMAILS", "PHONES"])).optional().describe("Leave empty unless the user actually needs contact details — each field is billed again per contact."),
        deduplicateBy: z.enum(["EMAIL", "COMPANY", "DOMAIN", "PHONE", "NONE"]).optional(),
        maxResults: z.number().int().positive().optional(),
        maxRevealCredits: z.number().int().positive().describe("Hard cap on credits this call may spend."),
      },
      async ({ confirmSpend, ...args }) => {
        if (!confirmSpend) {
          return toolError({
            message:
              "Refused: confirmSpend must be true. Tell the user exactly what this search will look " +
              "for and that Lusha bills per result (and again per revealed field) before calling this again.",
          });
        }
        try {
          return toolText(await saasClient.call("POST", "/lusha/export", args, 120_000));
        } catch (err) {
          return toolError(err);
        }
      },
    );

    server.tool(
      "get_credit_usage",
      "Reads the current Lusha provider credit balance/plan for this integration — creditsTotal, " +
        "creditsUsed, creditsAvailable, and creditScope (may be UNKNOWN — never invented, aloApp " +
        "never guesses this). Does not consume Lusha credits and is not metered against aloApp's " +
        "own usage quota. Call this whenever the user asks about remaining Lusha credits, or before " +
        "telling them whether a quote is affordable.",
      {},
      async () => {
        try {
          return toolText(await saasClient.call("GET", "/lusha/usage", undefined, 15_000));
        } catch (err) {
          return toolError(err);
        }
      },
    );

    server.tool(
      "quote_contact_reveal",
      "Estimates the Lusha credit cost of revealing specific fields for specific contacts — an " +
        "aloApp-side ESTIMATE only, never a provider-guaranteed reservation. NEVER performs a " +
        "reveal and NEVER spends a credit by itself. Pass each contact's exact canReveal array as " +
        "returned by search_contacts — do not recompute or guess the cost yourself, aloApp's " +
        "backend is authoritative for pricing. Tell the user the response's estimatedCredits, " +
        "creditsAvailable, and creditsRemaining/creditsAvailableAfter, and get their EXPLICIT " +
        "approval before calling reveal_contacts with a maxCredits you both agreed on. Never call " +
        "reveal_contacts automatically after this — always wait for the user's go-ahead.",
      {
        contacts: z.array(contactRevealSelection).min(1),
        requestedFields: z.array(z.enum(["EMAILS", "PHONES"])).min(1),
      },
      async (args) => {
        try {
          return toolText(await saasClient.call("POST", "/lusha/reveal/quote", args, 15_000));
        } catch (err) {
          return toolError(err);
        }
      },
    );

    server.tool(
      "get_setup_link",
      "Stage 4: mints a one-time link the user opens in their own browser to connect their Lusha " +
        "API key directly to aloApp. This server (and the LLM/MCP layer generally) never sees or " +
        "handles the credential itself — only this link. The link expires in a few minutes and can " +
        "only be used once; if the user doesn't complete it in time, call this again for a fresh " +
        "one. Requires an active Lusha entitlement (subscribe first if this returns " +
        "ENTITLEMENT_DENIED). Tell the user to open the returned setupUrl themselves.",
      {},
      async () => {
        try {
          return toolText(await saasClient.call("POST", "/integrations/lusha/setup", undefined, 15_000));
        } catch (err) {
          return toolError(err);
        }
      },
    );

    server.tool(
      "reveal_contacts",
      "SPENDS REAL LUSHA CREDITS. Reveals the requested fields for the given contacts. Requires " +
        "confirmSpend: true — set this only after the user has seen a quote_contact_reveal estimate " +
        "and explicitly agreed to spend; aloApp refuses to run otherwise " +
        "(CREDIT_CONFIRMATION_REQUIRED). Requires maxCredits set to exactly what the user approved — " +
        "aloApp refuses to spend more than this even if the live cost changed since the quote " +
        "(CREDIT_COST_CHANGED), and refuses if the provider's own credit balance is insufficient " +
        "(PROVIDER_CREDITS_EXHAUSTED). Pass the same canReveal data used for the quote. The " +
        "response's creditsCharged is the provider's own actual charge — it may differ from the " +
        "earlier estimatedCredits; report both distinctly, never conflate them. Never call this " +
        "automatically after quote_contact_reveal.",
      {
        contacts: z.array(contactRevealSelection).min(1),
        requestedFields: z.array(z.enum(["EMAILS", "PHONES"])).min(1),
        confirmSpend: z.boolean().describe("Must be true, and only after the user explicitly approved the quoted cost."),
        maxCredits: z.number().int().nonnegative().describe("Hard cap on credits this call may spend — exactly what the user approved."),
      },
      async (args) => {
        try {
          return toolText(await saasClient.call("POST", "/lusha/reveal", args, 60_000));
        } catch (err) {
          return toolError(err);
        }
      },
    );
  }

  return server;
}

// ---------------------------------------------------------------------------
// Entry point - only runs when this file is executed directly (`node index.js`), never on import.
// ---------------------------------------------------------------------------

const isMain = process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href;
if (isMain) {
  const MODE = (process.env.ALOAPP_MODE ?? "local").toLowerCase();
  if (MODE !== "local" && MODE !== "saas") {
    console.error(`Unknown ALOAPP_MODE '${MODE}' - must be "local" or "saas".`);
    process.exit(1);
  }

  let server;
  if (MODE === "saas") {
    const apiBaseUrl = process.env.ALOAPP_API_BASE_URL;
    const refreshToken = process.env.ALOAPP_REFRESH_TOKEN;
    if (!apiBaseUrl) {
      console.error("ALOAPP_MODE=saas requires ALOAPP_API_BASE_URL to be set (the remote HTTPS aloApp API).");
      process.exit(1);
    }
    const saasClient = createAloAppApiClient({
      serverName: "lusha",
      sessionId: process.env.ALOAPP_SESSION_ID ?? "lusha",
      apiBaseUrl,
      accessToken: process.env.ALOAPP_ACCESS_TOKEN,
      refreshToken,
    });
    server = createServer({ mode: "saas", saasClient });
  } else {
    server = createServer({
      mode: "local",
      localApiBaseUrl: process.env.LUSHA_API_BASE_URL ?? "http://localhost:8081",
      jarPath: process.env.LUSHA_API_JAR ?? join(REPO_ROOT, "services", "lusha-service", "target", "lusha-service-1.0.0.jar"),
      javaBin: process.env.PROSPECT_JAVA_BIN ?? join(process.env.HOME ?? "", ".sdkman/candidates/java/current/bin/java"),
    });
  }

  const transport = new StdioServerTransport();
  await server.connect(transport);
}
