#!/usr/bin/env node
// Local MCP adapter for knowledge-retrieval-service.
//
// This process does NOT reimplement anything: it is a thin translator between MCP tool calls
// (from an MCP client, e.g. Claude Desktop) and knowledge-retrieval-service's REST API
// (http://localhost:8081), which must be running separately. See ensure_api_running below for a
// convenience starter.
//
// This is an ALTERNATE path into the knowledge base, alongside (not instead of) the human path:
// web-app -> knowledge-backend -> knowledge-retrieval-service. An LLM client using this server
// talks directly to knowledge-retrieval-service and never goes through knowledge-backend (no
// prompt building, no answer synthesis here - just raw retrieved chunks).

import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import { z } from "zod";
import { spawn } from "node:child_process";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";
import { mkdirSync, openSync } from "node:fs";

const __dirname = dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = join(__dirname, "..", "..");

const API_BASE_URL = process.env.KNOWLEDGE_API_BASE_URL ?? "http://localhost:8081";
const JAR_PATH =
    process.env.KNOWLEDGE_API_JAR ??
    join(REPO_ROOT, "services", "knowledge-retrieval-service", "target", "knowledge-retrieval-service-0.1.0-SNAPSHOT.jar");
const JAVA_BIN = process.env.KNOWLEDGE_JAVA_BIN ?? "java";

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
    await apiCall("GET", "/system/health", undefined, 2_000);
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

const server = new McpServer({ name: "knowledge-retrieval-service", version: "1.0.0" });

server.tool(
  "ensure_api_running",
  "Checks whether the local knowledge-retrieval-service API (localhost:8081 by default) is up, " +
    "and starts it (as a detached background process running the packaged jar) if it is not. " +
    "Call this FIRST, before search_knowledge, since that tool depends on the API being " +
    "reachable. Free - no external provider is contacted.",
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
  "Reports whether the OpenSearch credential is configured, without exposing its value. Free. " +
    "Call before search_knowledge if you are unsure the credential is set up.",
  {},
  async () => toolText(await apiCall("GET", "/system/configuration")),
);

server.tool(
  "search_knowledge",
  "Searches the meeting-knowledge base (OpenSearch, semantic/kNN) for chunks relevant to a " +
    "question and returns them with score/source/document/metadata. Free - read-only search, no " +
    "external LLM call happens here; use the returned chunks as context to answer the question " +
    "yourself.",
  {
    question: z.string().min(1).describe("The question to search the knowledge base for."),
  },
  async ({ question }) => toolText(await apiCall("POST", "/tools/search_knowledge", { question }, 15_000)),
);

const transport = new StdioServerTransport();
await server.connect(transport);
