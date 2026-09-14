#!/usr/bin/env node
// Stage 3 MCP transport-layer smoke test.
//
// Real MCP client (this script) -> spawns the real lusha-mcp/mailchimp-mcp/gmail-mcp adapters as
// child processes over stdio, ALOAPP_MODE=saas -> aloApp shared auth/session layer -> the live
// deployed API Gateway -> JWT Authorizer -> entitlement check -> product Lambda. No mocks: no
// InMemoryTransport, no stubbed backend, no fake API Gateway. Uses the same reusable Stage 3 E2E
// user (aloapp-dev-e2e-stage3@example.com) whose credentials live only in Secrets Manager
// (aloapp/dev/e2e-user) - this script fetches them once, logs in for a fresh token pair, and never
// prints the password or a full token anywhere.
//
// Order matches the required gate sequence: Lusha, then Mailchimp only if Lusha passed, then
// Gmail only if Mailchimp passed.

import { execFileSync } from "node:child_process";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { StdioClientTransport } from "@modelcontextprotocol/sdk/client/stdio.js";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = path.join(__dirname, "..", "..");
const API_BASE = "https://u8dpd7s2n1.execute-api.us-east-1.amazonaws.com/prod";
const AWS_PROFILE = "aloapp-dev";
const AWS_REGION = "us-east-1";

function redact(value) {
  if (!value) return String(value);
  return value.length <= 16 ? "***REDACTED***" : `${value.slice(0, 10)}...REDACTED...${value.slice(-6)}`;
}

function scanForLeak(text, secrets, label) {
  for (const secret of secrets) {
    if (secret && text.includes(secret)) {
      throw new Error(`SECRET LEAK detected in ${label}: a protected value appeared verbatim in output`);
    }
  }
}

/**
 * Asserts the parsed tool response matches exactly what this smoke phase expects - never "it
 * returned some valid JSON". Returns nothing on success; throws with a clear diff otherwise.
 */
function assertSemanticResult(name, parsed, expected) {
  if (expected.type === "errorCode") {
    const actualCode = parsed?.error?.code;
    if (actualCode !== expected.code) {
      throw new Error(
        `${name}: expected error.code === "${expected.code}", got ${JSON.stringify(actualCode)}. Full body: ${JSON.stringify(parsed)}`,
      );
    }
  } else if (expected.type === "successEmpty") {
    if (parsed?.success !== true || !Array.isArray(parsed?.data) || parsed.data.length !== 0) {
      throw new Error(
        `${name}: expected {success:true, data:[]}, got ${JSON.stringify(parsed)}`,
      );
    }
  } else {
    throw new Error(`Unknown expected-result type: ${expected.type}`);
  }
}

async function smokeTestAdapter({ name, cwd, env, expectedTools, toolName, toolArgs, secretsToNeverLeak, expectedResult }) {
  console.log(`\n=== ${name}-mcp: spawning real MCP server over stdio (cwd=${cwd}) ===`);
  const transport = new StdioClientTransport({
    command: "node",
    args: ["index.js"],
    cwd,
    env: { ...process.env, ...env },
    stderr: "pipe",
  });

  let stderrBuf = "";
  if (transport.stderr) {
    transport.stderr.on("data", (chunk) => {
      stderrBuf += chunk.toString("utf8");
    });
  }

  const client = new Client({ name: "stage3-mcp-smoke-client", version: "1.0.0" }, { capabilities: {} });

  try {
    await client.connect(transport);
    console.log("  [1] MCP session initialized (real initialize handshake over stdio)");

    const toolsResult = await client.listTools();
    const toolNames = toolsResult.tools.map((t) => t.name).sort();
    console.log(`  [2] tools/list -> ${JSON.stringify(toolNames)}`);
    const missing = expectedTools.filter((t) => !toolNames.includes(t));
    if (missing.length > 0) {
      throw new Error(`Expected tools missing from tools/list: ${JSON.stringify(missing)}. Got: ${JSON.stringify(toolNames)}`);
    }

    const callResult = await client.callTool({ name: toolName, arguments: toolArgs });
    const resultText = (callResult.content ?? []).map((c) => c.text ?? "").join("\n");
    console.log(`  [3] tools/call(${toolName}, ${JSON.stringify(toolArgs)}) -> isError=${callResult.isError ?? false}`);
    console.log(`      structured response: ${resultText}`);

    // Let the child flush any trailing stderr before we scan it.
    await new Promise((resolve) => setTimeout(resolve, 400));

    scanForLeak(resultText, secretsToNeverLeak, `${name} tool response`);
    scanForLeak(stderrBuf, secretsToNeverLeak, `${name} stderr`);
    console.log(`  [4] no password/token leakage in response or stderr (${stderrBuf.length} bytes of stderr captured, scanned)`);

    let parsed;
    try {
      parsed = JSON.parse(resultText);
    } catch {
      throw new Error(`${name}: tool response was not valid JSON: ${resultText}`);
    }
    assertSemanticResult(name, parsed, expectedResult);
    console.log(`  [5] semantic result matches expected (${JSON.stringify(expectedResult)}) - not just "valid JSON returned"`);

    return { pass: true, toolNames, resultText, stderrLength: stderrBuf.length };
  } catch (err) {
    console.error(`  FAILED: ${err.message}`);
    return { pass: false, error: err.message, stderrTail: stderrBuf.slice(-2000) };
  } finally {
    await client.close().catch(() => {});
  }
}

function printSummary(results) {
  console.log("\n=== SUMMARY ===");
  for (const [name, r] of Object.entries(results)) {
    console.log(`${name}: ${r.pass ? "PASS" : "FAIL"}`);
  }
}

async function main() {
  console.log("=== Fetching Stage 3 E2E user credentials from Secrets Manager (never printed) ===");
  const secretJson = execFileSync(
    "aws",
    [
      "secretsmanager",
      "get-secret-value",
      "--secret-id",
      "aloapp/dev/e2e-user",
      "--profile",
      AWS_PROFILE,
      "--region",
      AWS_REGION,
      "--query",
      "SecretString",
      "--output",
      "text",
    ],
    { encoding: "utf8" },
  ).trim();
  const { email, password, userId } = JSON.parse(secretJson);

  // Every run logs in fresh, minting an independent refresh-token family - so every run also
  // needs its own session-cache namespace. Reusing a static sessionId across separate runs hits
  // the shared auth layer's own documented "a valid cache wins over bootstrap" rule: a leftover
  // cached family from a previous run's rotated tokens gets reused instead of this run's fresh
  // ones, and if that family was already rotated past, reuse detection revokes it, surfacing as
  // SESSION_REAUTHENTICATION_REQUIRED - a self-inflicted artifact of the test harness, not a
  // backend bug. A per-run suffix keeps every run's session cache collision-free.
  const RUN_ID = Date.now().toString(36);

  console.log("=== Logging in fresh via POST /api/v1/auth/login (real HTTPS call, real auth/session bootstrap) ===");
  const loginResp = await fetch(`${API_BASE}/api/v1/auth/login`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ email, password }),
  });
  if (!loginResp.ok) {
    throw new Error(`Login failed: HTTP ${loginResp.status}`);
  }
  const tokens = await loginResp.json();
  const accessToken = tokens.accessToken;
  const refreshToken = tokens.refreshToken;
  const secretsToNeverLeak = [password, accessToken, refreshToken];

  console.log(`userId=${userId}`);
  console.log(`accessToken=${redact(accessToken)} refreshToken=${redact(refreshToken)}`);

  const results = {};

  results.lusha = await smokeTestAdapter({
    name: "lusha",
    cwd: path.join(REPO_ROOT, "mcp", "lusha-mcp"),
    env: {
      ALOAPP_MODE: "saas",
      ALOAPP_API_BASE_URL: API_BASE,
      ALOAPP_SESSION_ID: `stage3-mcp-smoke-lusha-${RUN_ID}`,
      ALOAPP_ACCESS_TOKEN: accessToken,
      ALOAPP_REFRESH_TOKEN: refreshToken,
    },
    expectedTools: ["search_contacts", "get_credit_usage", "quote_contact_reveal", "reveal_contacts"],
    toolName: "get_credit_usage",
    toolArgs: {},
    secretsToNeverLeak,
    expectedResult: { type: "errorCode", code: "LUSHA_INTEGRATION_NOT_CONFIGURED" },
  });

  if (!results.lusha.pass) {
    printSummary(results);
    console.error("\nLusha smoke FAILED - stopping per instructions, not proceeding to Mailchimp.");
    process.exitCode = 1;
    return;
  }

  results.mailchimp = await smokeTestAdapter({
    name: "mailchimp",
    cwd: path.join(REPO_ROOT, "mcp", "mailchimp-mcp"),
    env: {
      ALOAPP_MODE: "saas",
      ALOAPP_API_BASE_URL: API_BASE,
      ALOAPP_SESSION_ID: `stage3-mcp-smoke-mailchimp-${RUN_ID}`,
      ALOAPP_ACCESS_TOKEN: accessToken,
      ALOAPP_REFRESH_TOKEN: refreshToken,
    },
    expectedTools: ["export_all_campaigns", "export_single_campaign", "import_contacts_from_file"],
    toolName: "export_single_campaign",
    toolArgs: { campaignId: "stage3-mcp-smoke-campaign" },
    secretsToNeverLeak,
    expectedResult: { type: "errorCode", code: "INTEGRATION_NOT_CONFIGURED" },
  });

  if (!results.mailchimp.pass) {
    printSummary(results);
    console.error("\nMailchimp smoke FAILED - stopping per instructions, not proceeding to Gmail.");
    process.exitCode = 1;
    return;
  }

  // Explicit opt-out for a run that must stop before Gmail even though Mailchimp passed (e.g.
  // Gmail has not been separately authorized/certified yet for this session).
  if (process.env.STAGE3_SMOKE_STOP_AFTER === "mailchimp") {
    printSummary(results);
    console.log("\nSTAGE3_SMOKE_STOP_AFTER=mailchimp set - stopping before Gmail as instructed.");
    process.exitCode = 0;
    return;
  }

  results.gmail = await smokeTestAdapter({
    name: "gmail",
    cwd: path.join(REPO_ROOT, "mcp", "gmail-mcp"),
    env: {
      ALOAPP_API_BASE_URL: API_BASE,
      ALOAPP_SESSION_ID: `stage3-mcp-smoke-gmail-${RUN_ID}`,
      ALOAPP_ACCESS_TOKEN: accessToken,
      ALOAPP_REFRESH_TOKEN: refreshToken,
    },
    expectedTools: [
      "list_connected_accounts",
      "connect_gmail_account",
      "disconnect_gmail_account",
      "list_emails",
      "get_email",
      "search_emails",
    ],
    toolName: "list_connected_accounts",
    toolArgs: {},
    secretsToNeverLeak,
    expectedResult: { type: "successEmpty" },
  });

  printSummary(results);
  process.exitCode = results.gmail.pass ? 0 : 1;
}

main().catch((err) => {
  console.error("FATAL:", err);
  process.exitCode = 1;
});
