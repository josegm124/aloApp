#!/usr/bin/env node
// MCP adapter for mailchimp-service. Two explicit, mutually exclusive modes (F003 §10):
//
//   ALOAPP_MODE=local (default) - unchanged from before F003. A thin translator between MCP tool
//     calls and mailchimp-service's local Spring Boot REST API (http://localhost:8080), which
//     ensure_api_running can start itself as a detached background process if it isn't already up.
//
//   ALOAPP_MODE=saas - production. Calls the configured remote HTTPS aloApp API
//     (ALOAPP_API_BASE_URL) with an Authorization: Bearer token (ALOAPP_ACCESS_TOKEN) on every
//     call. ensure_api_running is not merely disabled here - its registration, and the JAR-spawning
//     code path, are both inside the `if (MODE === "local")` block below and never execute in saas
//     mode at all. Only export_all_campaigns/export_single_campaign/import_contacts_from_file are
//     backed by a real SaaS endpoint as of F003 (the two Lambda handlers this feature built) - the
//     automation-workflow tools and check_configuration still point at the local-shaped path in
//     both modes, since no Lambda equivalent exists yet; calling them in saas mode will fail
//     against the real API Gateway rather than silently pretending to work.
//
// This adapter never talks to Lusha or the lusha-mcp process. The old single-call
// "search Lusha and add to Mailchimp" flow is now two MCP calls across two servers:
// lusha-mcp's lusha_search_prospects writes a file, and this server's import_contacts_from_file
// reads it. See that tool's description for how an LLM should chain them. (The production/saas
// path for this specific handoff still needs the S3 redesign, deferred to the Lusha phase - see
// F003 §11; import_contacts_from_file's saas-mode filePath only resolves against a Lambda's own
// ephemeral /tmp today.)
//
// Long-running exports (all-campaigns) run as background jobs tracked in an in-memory Map,
// because a single synchronous MCP tool call covering a multi-minute HTTP request risks
// timing out in Claude Desktop's UI.

import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import { z } from "zod";
import { spawn } from "node:child_process";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";
import { mkdirSync, openSync } from "node:fs";
import { randomUUID } from "node:crypto";

const __dirname = dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = join(__dirname, "..", "..");

const MODE = (process.env.ALOAPP_MODE ?? "local").toLowerCase();
if (MODE !== "local" && MODE !== "saas") {
  console.error(`Unknown ALOAPP_MODE '${MODE}' - must be "local" or "saas".`);
  process.exit(1);
}

const SAAS_API_BASE_URL = process.env.ALOAPP_API_BASE_URL;
const SAAS_ACCESS_TOKEN = process.env.ALOAPP_ACCESS_TOKEN;
if (MODE === "saas" && !SAAS_API_BASE_URL) {
  console.error("ALOAPP_MODE=saas requires ALOAPP_API_BASE_URL to be set (the remote HTTPS aloApp API).");
  process.exit(1);
}

const API_BASE_URL = MODE === "saas" ? SAAS_API_BASE_URL : (process.env.MAILCHIMP_API_BASE_URL ?? "http://localhost:8080");
const JAR_PATH =
    process.env.MAILCHIMP_API_JAR ??
    join(REPO_ROOT, "services", "mailchimp-service", "target", "mailchimp-service-1.0.0.jar");
const JAVA_BIN =
    process.env.PROSPECT_JAVA_BIN ?? join(process.env.HOME ?? "", ".sdkman/candidates/java/current/bin/java");

// ---------------------------------------------------------------------------
// HTTP helper - adds the SaaS Authorization header only in saas mode; local mode is byte-for-byte
// unchanged from before F003.
// ---------------------------------------------------------------------------

async function apiCall(method, path, body, timeoutMs = 30_000) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const headers = body !== undefined ? { "Content-Type": "application/json" } : {};
    if (MODE === "saas") {
      headers["Authorization"] = `Bearer ${SAAS_ACCESS_TOKEN ?? ""}`;
    }
    const res = await fetch(`${API_BASE_URL}${path}`, {
      method,
      headers,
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
// Background job store — export_all_campaigns is the only long-running tool.
// State lives only for this MCP process's lifetime (tied to the Claude Desktop session).
// ---------------------------------------------------------------------------

const jobs = new Map();

function startJob(kind, work) {
  const jobId = randomUUID();
  const job = { jobId, kind, status: "running", startedAt: new Date().toISOString(), finishedAt: null, result: null, error: null };
  jobs.set(jobId, job);
  work()
    .then((result) => {
      job.status = "done";
      job.result = result;
      job.finishedAt = new Date().toISOString();
    })
    .catch((err) => {
      job.status = "error";
      job.error = { message: err.message, status: err.status ?? null, body: err.body ?? null };
      job.finishedAt = new Date().toISOString();
    });
  return jobId;
}

// ---------------------------------------------------------------------------
// Server
// ---------------------------------------------------------------------------

const server = new McpServer({ name: "mailchimp-service", version: "1.0.0" });

// Local-only: this tool's registration, and the JAR-spawning code it contains, never execute in
// saas mode - not merely gated by a runtime check inside a shared code path (F003 §10).
if (MODE === "local") {
  server.tool(
    "ensure_api_running",
    "LOCAL DEVELOPMENT ONLY. Checks whether the local mailchimp-service API (localhost:8080 by " +
      "default) is up, and starts it (as a detached background process running the packaged jar) " +
      "if it is not. Call this FIRST, before any other tool in this server, since every other " +
      "tool depends on the API being reachable. Free — no external provider is contacted. Not " +
      "available at all when ALOAPP_MODE=saas.",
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
}

server.tool(
  "check_configuration",
  "Reports whether the Mailchimp credentials are registered in the macOS Keychain, without " +
    "exposing their values. Free. Call before an export if you are unsure credentials are set up.",
  {},
  async () => toolText(await apiCall("GET", "/api/v1/system/configuration")),
);

server.tool(
  "export_all_campaigns",
  "Starts a background job that downloads statistics for every Mailchimp campaign matching " +
    "the filters, one .xlsx file per campaign, under ~/Downloads/prospect-automation/mailchimp/. " +
    "This can take several minutes for large accounts, so it does NOT block: it returns a jobId " +
    "immediately. Poll check_job_status with that jobId to see when it's done and get the file " +
    "manifest. Free — Mailchimp does not charge per API call.",
  {
    status: z.string().optional().describe("Filter by campaign status, e.g. 'sent'."),
    deduplicateBy: z.enum(["EMAIL", "COMPANY", "DOMAIN", "PHONE", "NONE"]).optional(),
    includeRecipientActivity: z.boolean().optional(),
    sinceSendTime: z.string().optional().describe("ISO-8601 timestamp lower bound."),
    beforeSendTime: z.string().optional().describe("ISO-8601 timestamp upper bound."),
    maxCampaigns: z.number().int().positive().optional(),
  },
  async (args) => {
    const path = MODE === "saas" ? "/mailchimp/export" : "/api/v1/mailchimp/exports/campaigns";
    const jobId = startJob("export_all_campaigns", () => apiCall("POST", path, args, 30 * 60_000));
    return toolText({ jobId, status: "started", note: "Poll check_job_status with this jobId." });
  },
);

server.tool(
  "check_job_status",
  "Checks the status of a background job started by export_all_campaigns. Returns 'running', " +
    "'done' (with the result, e.g. the file manifest), or 'error' (with the failure detail).",
  { jobId: z.string() },
  async ({ jobId }) => {
    const job = jobs.get(jobId);
    if (!job) return toolError({ message: `No job with id ${jobId}` });
    return toolText(job);
  },
);

server.tool(
  "export_single_campaign",
  "Downloads statistics for one named Mailchimp campaign and writes it to its own .xlsx file. " +
    "Fast — runs synchronously. Use when the user named a specific campaign; otherwise use " +
    "export_all_campaigns. Free.",
  {
    campaignId: z.string(),
    deduplicateBy: z.enum(["EMAIL", "COMPANY", "DOMAIN", "PHONE", "NONE"]).optional(),
    includeRecipientActivity: z.boolean().optional(),
  },
  async ({ campaignId, ...rest }) => {
    const path =
      MODE === "saas" ? "/mailchimp/export" : `/api/v1/mailchimp/exports/campaigns/${encodeURIComponent(campaignId)}`;
    const body = MODE === "saas" ? { campaignId, ...rest } : rest;
    return toolText(await apiCall("POST", path, body, 60_000));
  },
);

server.tool(
  "list_automation_workflows",
  "Lists every Mailchimp automation / customer-journey workflow (e.g. 'TXOne', 'INETCO', " +
    "'ZSCALER'), with its workflowId and name. These are NOT regular campaigns and never show up " +
    "in export_all_campaigns — use this plus list_automation_emails or search_automations to find " +
    "the emails inside them. Free.",
  {},
  async () => toolText(await apiCall("GET", "/api/v1/mailchimp/automations", undefined, 20_000)),
);

server.tool(
  "list_automation_emails",
  "Lists the emails inside one automation/journey workflow — name, emailId, subject line, " +
    "status, send time. The returned emailId is what export_automation_email takes. Free.",
  { workflowId: z.string() },
  async ({ workflowId }) =>
    toolText(
      await apiCall(
        "GET",
        `/api/v1/mailchimp/automations/${encodeURIComponent(workflowId)}/emails`,
        undefined,
        20_000,
      ),
    ),
);

server.tool(
  "search_automations",
  "Finds a workflow and/or email by name (case-insensitive substring), without knowing their " +
    "ids first — e.g. workflow='TXOne', email='TXONE 2'. Never guesses: if more than one workflow " +
    "matches, both are returned in workflowMatches with emailMatches empty — read `message` and " +
    "narrow the search rather than picking one. Free.",
  {
    workflow: z.string().optional().describe("Substring to match against workflow names."),
    email: z.string().optional().describe("Substring to match against email names/subject lines."),
  },
  async ({ workflow, email }) => {
    const params = new URLSearchParams();
    if (workflow) params.set("workflow", workflow);
    if (email) params.set("email", email);
    return toolText(
      await apiCall("GET", `/api/v1/mailchimp/automations/search?${params}`, undefined, 20_000),
    );
  },
);

server.tool(
  "export_automation_email",
  "Downloads statistics for one email inside an automation/journey workflow and writes it to " +
    "its own .xlsx file, with the exact same schema as a regular campaign export. Fast — runs " +
    "synchronously. Requires both workflowId and emailId; use search_automations first if you only " +
    "know their names. Free.",
  {
    workflowId: z.string(),
    emailId: z.string(),
    deduplicateBy: z.enum(["EMAIL", "COMPANY", "DOMAIN", "PHONE", "NONE"]).optional(),
    includeRecipientActivity: z.boolean().optional(),
  },
  async ({ workflowId, emailId, ...rest }) =>
    toolText(
      await apiCall(
        "POST",
        `/api/v1/mailchimp/exports/automations/${encodeURIComponent(workflowId)}/emails/${encodeURIComponent(emailId)}`,
        rest,
        60_000,
      ),
    ),
);

server.tool(
  "import_contacts_from_file",
  "Loads a prospect .xlsx file that was already downloaded — typically by lusha-mcp's " +
    "lusha_search_prospects tool in this same session, or by an earlier session, or by a direct " +
    "call to lusha-service's POST /api/v1/lusha/prospects/export — into a Mailchimp audience, " +
    "creating that audience and an empty draft campaign if they don't already exist under the " +
    "given names. Free: this never contacts another provider, so it spends no credits and needs " +
    "no confirmSpend — the file was already paid for (if anything) when it was created.\n\n" +
    "THIS IS HALF OF THE OLD 'SEARCH AND IMPORT IN ONE CALL' FLOW: to reproduce it, first call " +
    "lusha-mcp's lusha_search_prospects, then pass its result's file.filePath here.\n\n" +
    "WHEN TO USE: the user already has a prospect export file (they named a file, or you already " +
    "ran lusha_search_prospects earlier in this conversation and have its file.filePath) and " +
    "wants it turned into a Mailchimp audience and campaign — \"load that Lusha file into a new " +
    "audience called X\", \"take the CISO export we just made and get it into Mailchimp\".\n\n" +
    "WHEN NOT TO USE: the user wants a fresh prospect search — that is lusha-mcp's job, not this " +
    "one. Do not call this tool speculatively to check whether a file exists; if you don't already " +
    "have a filePath from this session, ask the user for one or run a search first.\n\n" +
    "AUDIENCE: audienceName is matched case-insensitively against existing Mailchimp audiences — " +
    "an exact match is reused as-is (audienceCreated: false in the response); no match creates a " +
    "brand-new one (audienceCreated: true). Creating a new audience requires the backend's " +
    "app.mailchimp.audience-defaults to be filled in (application.yml) — if the call fails with " +
    "CONFIGURATION_ERROR, tell the user to set that up, or to reuse an existing audience name " +
    "instead (call check_configuration or ask them which audience to use).\n\n" +
    "CAMPAIGN: always created as an empty draft under campaignName — no subject, no content, " +
    "nothing sent. Tell the user it still needs to be finished in Mailchimp before sending.\n\n" +
    "RESULT: report audienceName/audienceId, whether it was created or reused, campaignName, and " +
    "the four contact counters (contactsCreated, contactsUpdated, contactsSkipped, contactsFailed) " +
    "— a PARTIAL_SUCCESS status with some skipped/failed contacts is normal, not a failure to " +
    "surface as an error.",
  {
    filePath: z
      .string()
      .describe(
        "Absolute path to the .xlsx file — typically the file.filePath from a prior " +
          "lusha_search_prospects result. Must be under ~/Downloads/prospect-automation/lusha/ " +
          "on this machine; a path anywhere else is refused.",
      ),
    audienceName: z
      .string()
      .describe(
        "Destination Mailchimp audience name, matched case-insensitively. Reused if an audience " +
          "with this exact name already exists; otherwise a new one is created with this name.",
      ),
    campaignName: z
      .string()
      .describe("Title for the empty draft campaign created alongside the audience."),
    deduplicateBy: z
      .enum(["EMAIL", "COMPANY", "DOMAIN", "PHONE", "NONE"])
      .optional()
      .describe("Column used to remove duplicate rows found in the file. Defaults to EMAIL."),
    statusIfNew: z
      .enum(["subscribed", "pending", "transactional", "unsubscribed"])
      .optional()
      .describe(
        "Subscription status for contacts Mailchimp has never seen. Existing contacts keep their " +
          "current status regardless. Defaults to 'subscribed'.",
      ),
    tags: z
      .array(z.string())
      .optional()
      .describe("Mailchimp tags applied to every imported contact, e.g. [\"lusha-import\"]."),
  },
  async (args) => {
    const path = MODE === "saas" ? "/mailchimp/import" : "/api/v1/mailchimp/imports/from-file";
    return toolText(await apiCall("POST", path, args, 120_000));
  },
);

const transport = new StdioServerTransport();
await server.connect(transport);
