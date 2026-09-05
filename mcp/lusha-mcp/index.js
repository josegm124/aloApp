#!/usr/bin/env node
// Local MCP adapter for lusha-service.
//
// This process does NOT reimplement anything: it is a thin translator between MCP tool calls
// (from Claude Desktop) and the lusha-service Spring Boot REST API (http://localhost:8081),
// which must be running separately. See ensure_api_running below for a convenience starter.
//
// This adapter never talks to Mailchimp or the mailchimp-mcp process. The old single-call
// "search Lusha and add to Mailchimp" flow is now two MCP calls across two servers: this
// server's lusha_search_prospects writes a file, and mailchimp-mcp's import_contacts_from_file
// reads it. See that tool's description below for how an LLM should chain them.
//
// Paid Lusha operations stay synchronous and gated behind an explicit confirmSpend flag, since
// they must never fire silently.

import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import { z } from "zod";
import { spawn } from "node:child_process";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";
import { mkdirSync, openSync } from "node:fs";

const __dirname = dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = join(__dirname, "..", "..");

const API_BASE_URL = process.env.LUSHA_API_BASE_URL ?? "http://localhost:8081";
const JAR_PATH =
    process.env.LUSHA_API_JAR ??
    join(REPO_ROOT, "services", "lusha-service", "target", "lusha-service-1.0.0.jar");
const JAVA_BIN =
    process.env.PROSPECT_JAVA_BIN ?? join(process.env.HOME ?? "", ".sdkman/candidates/java/current/bin/java");

// ---------------------------------------------------------------------------
// HTTP helper
// ---------------------------------------------------------------------------

async function apiCall(method, path, body, timeoutMs = 30_000) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const res = await fetch(`${API_BASE_URL}${path}`, {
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
}

async function isApiHealthy() {
  try {
    await apiCall("GET", "/api/v1/system/health", undefined, 2_000);
    return true;
  } catch {
    return false;
  }
}

function toolText(value) {
  return { content: [{ type: "text", text: typeof value === "string" ? value : JSON.stringify(value, null, 2) }] };
}

function toolError(value) {
  return { ...toolText(value), isError: true };
}

// ---------------------------------------------------------------------------
// Server
// ---------------------------------------------------------------------------

const server = new McpServer({ name: "lusha-service", version: "1.0.0" });

server.tool(
  "ensure_api_running",
  "Checks whether the local lusha-service API (localhost:8081 by default) is up, and starts it " +
    "(as a detached background process running the packaged jar) if it is not. Call this FIRST, " +
    "before any other tool in this server, since every other tool depends on the API being " +
    "reachable. Free — no external provider is contacted.",
  {},
  async () => {
    if (await isApiHealthy()) {
      return toolText({ status: "already_running", apiBaseUrl: API_BASE_URL });
    }

    const logDir = join(__dirname, "logs");
    mkdirSync(logDir, { recursive: true });
    const logFd = openSync(join(logDir, "api.log"), "a");

    const child = spawn(JAVA_BIN, ["-jar", JAR_PATH], {
      detached: true,
      stdio: ["ignore", logFd, logFd],
    });
    child.unref();

    const deadline = Date.now() + 60_000;
    while (Date.now() < deadline) {
      await new Promise((r) => setTimeout(r, 1_500));
      if (await isApiHealthy()) {
        return toolText({ status: "started", apiBaseUrl: API_BASE_URL, pid: child.pid });
      }
    }
    return toolError({
      status: "timeout",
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

const transport = new StdioServerTransport();
await server.connect(transport);
