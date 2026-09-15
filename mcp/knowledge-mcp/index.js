#!/usr/bin/env node
// MCP adapter for the Meeting Knowledge Assistant. Two explicit, mutually exclusive modes
// (§12, mirroring mailchimp-mcp/lusha-mcp/gmail-mcp's F003+ pattern):
//
//   ALOAPP_MODE=local (default) - unchanged from before Meeting V1. A thin translator between MCP
//     tool calls and knowledge-retrieval-service's local REST API (http://localhost:8081), which
//     ensure_api_running can start itself as a detached background process if it isn't already up.
//     This is an ALTERNATE path into the OLD local knowledge base (the Finkok manual demo,
//     docs/knowledge/current-rag-discovery.md), alongside (not instead of) the human path
//     web-app -> knowledge-backend -> knowledge-retrieval-service - it never goes through
//     knowledge-backend, and it is NOT the Meeting V1 SaaS product below.
//
//   ALOAPP_MODE=saas - production. Calls the configured remote HTTPS aloApp API
//     (ALOAPP_API_BASE_URL) via the shared aloApp auth/client module (../shared/aloapp-api-client.js),
//     which transparently refreshes the access token. This is Meeting Knowledge Assistant V1: each
//     user's own private, tenant-isolated documents (§1 - never the shared local Finkok index).
//     ensure_api_running's registration, and the JAR-spawning code path, are both inside the
//     `if (mode === "local")` block and never execute in saas mode at all (§12: "elimina la
//     dependencia operacional de localhost:8081 en SaaS mode").

import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import { z } from "zod";
import { spawn } from "node:child_process";
import { fileURLToPath, pathToFileURL } from "node:url";
import { dirname, join, basename } from "node:path";
import { mkdirSync, openSync } from "node:fs";
import { readFile } from "node:fs/promises";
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
// Server construction is factored into createServer() so tests can drive the real McpServer over
// an in-memory transport instead of spawning this process - same convention as mailchimp-mcp/
// lusha-mcp/gmail-mcp.
// ---------------------------------------------------------------------------

export function createServer({ mode, localApiBaseUrl, jarPath, javaBin, saasClient } = {}) {
  const server = new McpServer({ name: "knowledge-retrieval-service", version: "1.0.0" });

  if (mode === "local") {
    const apiBaseUrl = localApiBaseUrl ?? "http://localhost:8081";

    async function apiCall(method, path, body, timeoutMs = 30_000) {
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
    }

    async function isApiHealthy() {
      try {
        await apiCall("GET", "/system/health", undefined, 2_000);
        return true;
      } catch {
        return false;
      }
    }

    server.tool(
      "ensure_api_running",
      "Checks whether the local knowledge-retrieval-service API (localhost:8081 by default) is up, " +
        "and starts it (as a detached background process running the packaged jar) if it is not. " +
        "Call this FIRST, before search_knowledge, since that tool depends on the API being " +
        "reachable. Free - no external provider is contacted.",
      {},
      async () => {
        if (await isApiHealthy()) {
          return toolText({ status: "already_running", apiBaseUrl });
        }

        const logDir = join(__dirname, "logs");
        mkdirSync(logDir, { recursive: true });
        const logFd = openSync(join(logDir, "api.log"), "a");

        const child = spawn(javaBin ?? "java", ["-jar", jarPath], {
          detached: true,
          stdio: ["ignore", logFd, logFd],
        });
        child.unref();

        const deadline = Date.now() + 60_000;
        while (Date.now() < deadline) {
          await new Promise((r) => setTimeout(r, 1_500));
          if (await isApiHealthy()) {
            return toolText({ status: "started", apiBaseUrl, pid: child.pid });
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
      "Reports whether the OpenSearch credential is configured, without exposing its value. Free. " +
        "Call before search_knowledge if you are unsure the credential is set up.",
      {},
      async () => toolText(await apiCall("GET", "/system/configuration")),
    );

    server.tool(
      "search_knowledge",
      "Searches the local demo knowledge base (OpenSearch, semantic/kNN) for chunks relevant to a " +
        "question and returns them with score/source/document/metadata. Free - read-only search, no " +
        "external LLM call happens here; use the returned chunks as context to answer the question " +
        "yourself.",
      {
        question: z.string().min(1).describe("The question to search the knowledge base for."),
      },
      async ({ question }) => toolText(await apiCall("POST", "/tools/search_knowledge", { question }, 15_000)),
    );
  }

  if (mode === "saas") {
    server.tool(
      "upload_document",
      "Uploads a local file (.txt, .md, .docx, or .pdf) as a new, private Meeting document - only " +
        "you can ever ask questions about it (§8: tenant-isolated by userId, never shared). " +
        "Orchestrates the full handoff: requests a presigned upload URL from aloApp, uploads the " +
        "file directly to it (the bytes never pass through this MCP call's own request/response), " +
        "and returns the new document's id with status PENDING. Free - uploading and ingestion are " +
        "not metered; only ask (below) is a billable Meeting execution.\n\n" +
        "Ingestion (extracting text, chunking, embedding, indexing) then runs asynchronously - call " +
        "get_document_status with the returned documentId to check when it becomes READY (or " +
        "FAILED, with a reason) before calling ask about it.",
      {
        filePath: z.string().describe("Absolute path to the local .txt/.md/.docx/.pdf file to upload."),
      },
      async ({ filePath }) => {
        try {
          const fileBytes = await readFile(filePath);
          const filename = basename(filePath);
          const registered = await saasClient.call("POST", "/meeting/documents", { filename }, 15_000);
          const { documentId, uploadUrl, uploadMethod } = registered.data;

          const uploadResponse = await fetch(uploadUrl, { method: uploadMethod ?? "PUT", body: fileBytes });
          if (!uploadResponse.ok) {
            return toolError({
              message: `Uploaded document record ${documentId} was created, but the file upload itself failed with HTTP ${uploadResponse.status}. Call delete_document to clean up, then retry.`,
            });
          }

          return toolText({ documentId, filename, status: "PENDING" });
        } catch (err) {
          return toolError(err);
        }
      },
    );

    server.tool(
      "list_documents",
      "Lists the caller's own Meeting documents - never another user's (§8). Each entry reports " +
        "documentId, filename, status (PENDING/PROCESSING/READY/FAILED), chunkCount, and " +
        "failureReason if FAILED. Free.",
      {},
      async () => {
        try {
          return toolText(await saasClient.call("GET", "/meeting/documents", undefined, 15_000));
        } catch (err) {
          return toolError(err);
        }
      },
    );

    server.tool(
      "get_document_status",
      "Checks one document's ingestion status by id. Call this after upload_document until status " +
        "is READY (safe to ask about it) or FAILED (check failureReason - ingestion will not be " +
        "retried automatically, re-upload instead). Free.",
      {
        documentId: z.string().describe("The documentId from a prior upload_document or list_documents result."),
      },
      async ({ documentId }) => {
        try {
          return toolText(await saasClient.call("GET", `/meeting/documents/${encodeURIComponent(documentId)}`, undefined, 15_000));
        } catch (err) {
          return toolError(err);
        }
      },
    );

    server.tool(
      "delete_document",
      "Permanently deletes one of the caller's own documents - the original file, every indexed " +
        "chunk, and the record itself. Cannot target another user's document (§8 - returns " +
        "DOCUMENT_NOT_FOUND either way, never confirms whether it belongs to someone else). Free, " +
        "and cannot be undone.",
      {
        documentId: z.string().describe("The documentId to delete."),
      },
      async ({ documentId }) => {
        try {
          return toolText(await saasClient.call("DELETE", `/meeting/documents/${encodeURIComponent(documentId)}`, undefined, 15_000));
        } catch (err) {
          return toolError(err);
        }
      },
    );

    server.tool(
      "ask",
      "Asks a question against the caller's own uploaded Meeting documents only (§8/§11 - " +
        "retrieval is always filtered by the authenticated userId, never a value this tool could " +
        "influence). Retrieves the most relevant chunks from READY documents, then generates an " +
        "answer grounded in them (Claude Haiku 4.5 - §3). SPENDS ONE METERED MEETING EXECUTION " +
        "(§4 - 200/month) only if the question actually reaches the LLM; a failure before that " +
        "(auth/entitlement/quota/retrieval) is never billed. Documents still PENDING/PROCESSING " +
        "are not yet searchable - check get_document_status first if the answer seems to be " +
        "missing something you just uploaded.",
      {
        question: z.string().min(1).describe("The question to ask, in the same language you want the answer in."),
      },
      async ({ question }) => {
        try {
          return toolText(await saasClient.call("POST", "/meeting/ask", { question }, 30_000));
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
      serverName: "knowledge",
      sessionId: process.env.ALOAPP_SESSION_ID ?? "knowledge",
      apiBaseUrl,
      accessToken: process.env.ALOAPP_ACCESS_TOKEN,
      refreshToken,
    });
    server = createServer({ mode: "saas", saasClient });
  } else {
    server = createServer({
      mode: "local",
      localApiBaseUrl: process.env.KNOWLEDGE_API_BASE_URL ?? "http://localhost:8081",
      jarPath:
        process.env.KNOWLEDGE_API_JAR ??
        join(REPO_ROOT, "services", "knowledge-retrieval-service", "target", "knowledge-retrieval-service-0.1.0-SNAPSHOT.jar"),
      javaBin: process.env.KNOWLEDGE_JAVA_BIN ?? "java",
    });
  }

  const transport = new StdioServerTransport();
  await server.connect(transport);
}
