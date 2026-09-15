#!/usr/bin/env node
// MCP adapter for mailchimp-service. Two explicit, mutually exclusive modes (F003 §10):
//
//   ALOAPP_MODE=local (default) - unchanged from before F003. A thin translator between MCP tool
//     calls and mailchimp-service's local Spring Boot REST API (http://localhost:8080), which
//     ensure_api_running can start itself as a detached background process if it isn't already up.
//
//   ALOAPP_MODE=saas - production. Calls the configured remote HTTPS aloApp API
//     (ALOAPP_API_BASE_URL) via the shared aloApp auth/client module (../shared/aloapp-api-client.js
//     - Stage 1), which transparently refreshes the 15-minute access token and rotates the
//     refresh token, surviving both a long session and a process restart. ensure_api_running is
//     not merely disabled here - its registration, and the JAR-spawning code path, are both inside
//     the `if (mode === "local")` block below and never execute in saas mode at all. Only
//     export_all_campaigns/export_single_campaign/import_contacts_from_file are backed by a real
//     SaaS endpoint as of F003 (the two Lambda handlers this feature built) - the automation-
//     workflow tools and check_configuration still point at the local-shaped path in both modes,
//     since no Lambda equivalent exists yet; calling them in saas mode will fail against the real
//     API Gateway rather than silently pretending to work.
//
// This adapter never talks to Lusha or the lusha-mcp process. The old single-call
// "search Lusha and add to Mailchimp" flow is now two MCP calls across two servers:
// - local mode: lusha-mcp's lusha_search_prospects writes a file, and this server's
//   import_contacts_from_file reads it (both share one machine's filesystem).
// - saas mode: lusha-mcp's export_prospects uploads to a temporary S3 object instead (its own
//   Lambda's /tmp is invisible to this one), and import_contacts_from_file accepts that object's
//   s3Bucket/s3Key in place of filePath (D5 - closed; was deferred as F003 §11).
// See import_contacts_from_file's description for how an LLM should chain either pair.
//
// Long-running exports (all-campaigns) run as background jobs tracked in an in-memory Map,
// because a single synchronous MCP tool call covering a multi-minute HTTP request risks
// timing out in Claude Desktop's UI.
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
import { randomUUID } from "node:crypto";
import { createAloAppApiClient } from "../shared/aloapp-api-client.js";

const __dirname = dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = join(__dirname, "..", "..");

function toolText(value) {
  return { content: [{ type: "text", text: typeof value === "string" ? value : JSON.stringify(value, null, 2) }] };
}

function toolError(value) {
  return { ...toolText(value), isError: true };
}

// ---------------------------------------------------------------------------
// Local-mode HTTP helper - byte-for-byte the same behavior as before Stage 1.
// ---------------------------------------------------------------------------

function buildLocalApiCall(apiBaseUrl) {
  return async function apiCall(method, path, body, timeoutMs = 30_000) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), timeoutMs);
    try {
      const headers = body !== undefined ? { "Content-Type": "application/json" } : {};
      const res = await fetch(`${apiBaseUrl}${path}`, {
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
  };
}

// ---------------------------------------------------------------------------
// Server construction
// ---------------------------------------------------------------------------

/**
 * @param {object} opts
 * @param {"local"|"saas"} opts.mode
 * @param {string} opts.localApiBaseUrl - local mode only (also used to report apiBaseUrl in tool output).
 * @param {string} [opts.jarPath] - local mode only.
 * @param {string} [opts.javaBin] - local mode only.
 * @param {object} [opts.saasClient] - saas mode only; an object with a `call(method, path, body, timeoutMs)`
 *   method - normally the shared aloApp API client, injectable here for tests.
 */
export function createServer({ mode, localApiBaseUrl, jarPath, javaBin, saasClient } = {}) {
  const server = new McpServer({ name: "mailchimp-service", version: "1.0.0" });

  const localApiCall = mode === "local" ? buildLocalApiCall(localApiBaseUrl) : null;
  const callApi = async (method, path, body, timeoutMs) => {
    try {
      return await (mode === "saas" ? saasClient.call(method, path, body, timeoutMs) : localApiCall(method, path, body, timeoutMs));
    } catch (err) {
      // The SDK maps thrown errors to message-only tool results. Preserve the backend
      // envelope for synchronous tools as well as the existing background-job path.
      if (mode === "saas" && err.body) {
        const wrapped = new Error(JSON.stringify(err.body));
        wrapped.status = err.status;
        wrapped.body = err.body;
        throw wrapped;
      }
      throw err;
    }
  };

  async function isApiHealthy() {
    try {
      await localApiCall("GET", "/api/v1/system/health", undefined, 2_000);
      return true;
    } catch {
      return false;
    }
  }

  // Local-only: this tool's registration, and the JAR-spawning code it contains, never execute in
  // saas mode - not merely gated by a runtime check inside a shared code path (F003 §10).
  if (mode === "local") {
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
          status: "timeout",
          message: "The API process was launched but did not become healthy within 60s. Check " + join(logDir, "api.log"),
        });
      },
    );
  }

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

  server.tool(
    "check_configuration",
    "Reports whether the Mailchimp credentials are registered in the macOS Keychain, without " +
      "exposing their values. Free. Call before an export if you are unsure credentials are set up.",
    {},
    async () => toolText(await callApi("GET", "/api/v1/system/configuration")),
  );

  // SaaS-only (Stage 4): local mode has no entitlements/setup-session concept, so this tool is
  // simply not registered there - same "never execute in the other mode" guarding as
  // ensure_api_running above, just the opposite condition.
  if (mode === "saas") {
    server.tool(
      "get_setup_link",
      "Stage 4: mints a one-time link the user opens in their own browser to connect their " +
        "Mailchimp API key directly to aloApp. This server (and the LLM/MCP layer generally) " +
        "never sees or handles the credential itself — only this link. The link expires in a few " +
        "minutes and can only be used once; if the user doesn't complete it in time, call this " +
        "again for a fresh one. Requires an active Mailchimp entitlement (subscribe first if this " +
        "returns ENTITLEMENT_DENIED). Tell the user to open the returned setupUrl themselves.",
      {},
      async () => {
        try {
          return toolText(await saasClient.call("POST", "/integrations/mailchimp/setup", undefined, 15_000));
        } catch (err) {
          return toolError(err.body ?? { message: err.message });
        }
      },
    );
  }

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
      const path = mode === "saas" ? "/mailchimp/export" : "/api/v1/mailchimp/exports/campaigns";
      const jobId = startJob("export_all_campaigns", () => callApi("POST", path, args, 30 * 60_000));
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
      const path = mode === "saas" ? "/mailchimp/export" : `/api/v1/mailchimp/exports/campaigns/${encodeURIComponent(campaignId)}`;
      const body = mode === "saas" ? { campaignId, ...rest } : rest;
      return toolText(await callApi("POST", path, body, 60_000));
    },
  );

  server.tool(
    "list_automation_workflows",
    "Lists every Mailchimp automation / customer-journey workflow (e.g. 'TXOne', 'INETCO', " +
      "'ZSCALER'), with its workflowId and name. These are NOT regular campaigns and never show up " +
      "in export_all_campaigns — use this plus list_automation_emails or search_automations to find " +
      "the emails inside them. Free.",
    {},
    async () => toolText(await callApi("GET", "/api/v1/mailchimp/automations", undefined, 20_000)),
  );

  server.tool(
    "list_automation_emails",
    "Lists the emails inside one automation/journey workflow — name, emailId, subject line, " +
      "status, send time. The returned emailId is what export_automation_email takes. Free.",
    { workflowId: z.string() },
    async ({ workflowId }) =>
      toolText(await callApi("GET", `/api/v1/mailchimp/automations/${encodeURIComponent(workflowId)}/emails`, undefined, 20_000)),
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
      return toolText(await callApi("GET", `/api/v1/mailchimp/automations/search?${params}`, undefined, 20_000));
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
        await callApi(
          "POST",
          `/api/v1/mailchimp/exports/automations/${encodeURIComponent(workflowId)}/emails/${encodeURIComponent(emailId)}`,
          rest,
          60_000,
        ),
      ),
  );

  server.tool(
    "import_contacts_from_file",
    "Loads prospects already searched by lusha-mcp into a Mailchimp audience, creating that " +
      "audience and an empty draft campaign if they don't already exist under the given names. " +
      "Free: this never contacts another provider, so it spends no credits and needs no " +
      "confirmSpend — the search was already paid for (if anything) when it ran.\n\n" +
      "THIS IS HALF OF THE OLD 'SEARCH AND IMPORT IN ONE CALL' FLOW: to reproduce it, first call " +
      "lusha-mcp's search+export tool, then pass its result here:\n" +
      "  - Local mode (this same machine): lusha-mcp's lusha_search_prospects writes an .xlsx file " +
      "— pass its result's file.filePath as filePath.\n" +
      "  - SaaS mode (aloApp production): lusha-mcp's export_prospects uploads to a temporary S3 " +
      "object — pass its result's bucket and key as s3Bucket/s3Key instead. That object is deleted " +
      "as soon as this call reads it (or automatically within 24 hours regardless); never call " +
      "import_contacts_from_file twice with the same s3Key expecting it to still be there.\n\n" +
      "WHEN TO USE: the user already has prospects from an earlier lusha-mcp search/export call in " +
      "this session (or a prior one, if they still have the filePath) and wants them turned into a " +
      "Mailchimp audience and campaign — \"load those prospects into a new audience called X\", " +
      "\"take the CISO export we just made and get it into Mailchimp\".\n\n" +
      "WHEN NOT TO USE: the user wants a fresh prospect search — that is lusha-mcp's job, not this " +
      "one. Do not call this tool speculatively to check whether a file/object exists; if you " +
      "don't already have a filePath or bucket/key from this session, ask the user or run a " +
      "search/export first.\n\n" +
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
        .optional()
        .describe(
          "LOCAL MODE ONLY. Absolute path to the .xlsx file — typically the file.filePath from a " +
            "prior lusha_search_prospects result. Must be under " +
            "~/Downloads/prospect-automation/lusha/ on this machine; a path anywhere else is " +
            "refused. Mutually exclusive with s3Bucket/s3Key.",
        ),
      s3Bucket: z
        .string()
        .optional()
        .describe("SAAS MODE ONLY. The bucket from a prior export_prospects result. Must be paired with s3Key."),
      s3Key: z
        .string()
        .optional()
        .describe("SAAS MODE ONLY. The key from a prior export_prospects result. Must be paired with s3Bucket."),
      audienceName: z
        .string()
        .describe(
          "Destination Mailchimp audience name, matched case-insensitively. Reused if an audience " +
            "with this exact name already exists; otherwise a new one is created with this name.",
        ),
      campaignName: z.string().describe("Title for the empty draft campaign created alongside the audience."),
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
      tags: z.array(z.string()).optional().describe("Mailchimp tags applied to every imported contact, e.g. [\"lusha-import\"]."),
    },
    async (args) => {
      const hasFilePath = !!args.filePath;
      const hasS3Ref = !!args.s3Bucket && !!args.s3Key;
      if (hasFilePath === hasS3Ref) {
        return toolError({
          message:
            "Pass exactly one of filePath (local mode) or s3Bucket+s3Key (saas mode) - never both, never neither.",
        });
      }
      const path = mode === "saas" ? "/mailchimp/import" : "/api/v1/mailchimp/imports/from-file";
      return toolText(await callApi("POST", path, args, 120_000));
    },
  );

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
      serverName: "mailchimp",
      sessionId: process.env.ALOAPP_SESSION_ID ?? "mailchimp",
      apiBaseUrl,
      accessToken: process.env.ALOAPP_ACCESS_TOKEN,
      refreshToken,
    });
    server = createServer({ mode: "saas", saasClient });
  } else {
    server = createServer({
      mode: "local",
      localApiBaseUrl: process.env.MAILCHIMP_API_BASE_URL ?? "http://localhost:8080",
      jarPath: process.env.MAILCHIMP_API_JAR ?? join(REPO_ROOT, "services", "mailchimp-service", "target", "mailchimp-service-1.0.0.jar"),
      javaBin: process.env.PROSPECT_JAVA_BIN ?? join(process.env.HOME ?? "", ".sdkman/candidates/java/current/bin/java"),
    });
  }

  const transport = new StdioServerTransport();
  await server.connect(transport);
}
