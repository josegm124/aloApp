import { test } from "node:test";
import assert from "node:assert/strict";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { InMemoryTransport } from "@modelcontextprotocol/sdk/inMemory.js";
import { createServer } from "./index.js";
import childProcess from "node:child_process";
import { syncBuiltinESMExports } from "node:module";

test("all four SaaS tools avoid direct network calls and local process spawning", async (t) => {
  t.mock.method(childProcess, "spawn", () => { throw new Error("SaaS must not spawn"); });
  syncBuiltinESMExports();
  t.after(() => { t.mock.restoreAll(); syncBuiltinESMExports(); });
  t.mock.method(globalThis, "fetch", () => { throw new Error("Direct fetch is forbidden in adapter"); });
  const saasClient = fakeSaasClient(() => ({ success: true }));
  const { client, server } = await connect({ mode: "saas", saasClient });
  t.after(async () => { await client.close(); await server.close(); });
  const selection = { contacts: [{ contactId: "c1", canReveal: [{ field: "EMAILS", credits: 2 }] }], requestedFields: ["EMAILS"] };
  for (const [name, args] of [["search_contacts", { jobTitles: ["CTO"] }], ["get_credit_usage", {}],
    ["quote_contact_reveal", selection], ["reveal_contacts", { ...selection, confirmSpend: true, maxCredits: 2 }]]) {
    const result = await client.callTool({ name, arguments: args });
    assert.ok(!result.isError, JSON.stringify(result));
  }
  assert.equal(saasClient.calls.length, 4);
});

for (const code of ["CREDIT_CONFIRMATION_REQUIRED", "CREDIT_COST_CHANGED", "PROVIDER_CREDITS_EXHAUSTED"]) {
  test(code + " and backend credit details survive unchanged, with no automatic follow-up", async (t) => {
    const body = { success: false, error: { code, quotedCredits: 2, currentRequiredCredits: 8 }, executionId: "e1" };
    const saasClient = fakeSaasClient(() => { const error = new Error("backend"); error.body = body; throw error; });
    const { client, server } = await connect({ mode: "saas", saasClient });
    t.after(async () => { await client.close(); await server.close(); });
    const result = await client.callTool({ name: "reveal_contacts", arguments: {
      contacts: [{ contactId: "c1", canReveal: [{ field: "EMAILS", credits: 2 }] }],
      requestedFields: ["EMAILS"], confirmSpend: false, maxCredits: 2,
    } });
    assert.equal(result.isError, true);
    assert.deepEqual(resultJson(result), body);
    assert.equal(saasClient.calls[0].body.confirmSpend, false);
    assert.equal(saasClient.calls.length, 1);
  });
}

test("get_setup_link (Stage 4) calls POST /integrations/lusha/setup and passes the response through unchanged", async (t) => {
  const saasClient = fakeSaasClient(() => ({ setupUrl: "https://api.example.com/prod/integrations/lusha/setup/rawtoken123" }));
  const { client, server } = await connect({ mode: "saas", saasClient });
  t.after(async () => { await client.close(); await server.close(); });

  const result = await client.callTool({ name: "get_setup_link", arguments: {} });

  assert.ok(!result.isError, JSON.stringify(result));
  assert.equal(saasClient.calls[0].method, "POST");
  assert.equal(saasClient.calls[0].path, "/integrations/lusha/setup");
  assert.deepEqual(resultJson(result), { setupUrl: "https://api.example.com/prod/integrations/lusha/setup/rawtoken123" });
});

test("get_setup_link surfaces ENTITLEMENT_DENIED unchanged, without inventing a credential", async (t) => {
  const body = { success: false, error: { code: "ENTITLEMENT_DENIED", message: "No active LUSHA entitlement for this account." } };
  const saasClient = fakeSaasClient(() => { const error = new Error("backend"); error.body = body; throw error; });
  const { client, server } = await connect({ mode: "saas", saasClient });
  t.after(async () => { await client.close(); await server.close(); });

  const result = await client.callTool({ name: "get_setup_link", arguments: {} });

  assert.equal(result.isError, true);
  assert.deepEqual(resultJson(result), body);
});

/** Connects a real Client to a real McpServer built by createServer(), over an in-memory transport. */
async function connect(opts) {
  const server = createServer(opts);
  const [clientTransport, serverTransport] = InMemoryTransport.createLinkedPair();
  const client = new Client({ name: "test-client", version: "1.0.0" });
  await Promise.all([server.connect(serverTransport), client.connect(clientTransport)]);
  return { server, client };
}

function fakeSaasClient(handler) {
  const calls = [];
  return {
    calls,
    async call(method, path, body, timeoutMs) {
      calls.push({ method, path, body, timeoutMs });
      return handler(method, path, body);
    },
  };
}

function resultJson(result) {
  return JSON.parse(result.content[0].text);
}

test("saas mode exposes exactly the six approved tools - no combined/wrapper tools", async () => {
  const saasClient = fakeSaasClient(() => ({ success: true }));
  const { client } = await connect({ mode: "saas", saasClient });

  const { tools } = await client.listTools();
  const names = tools.map((t) => t.name).sort();

  // Stage 4 added get_setup_link additively; D5 added export_prospects additively - the original
  // four F003/F005 tools are unchanged.
  assert.deepEqual(names, [
    "export_prospects",
    "get_credit_usage",
    "get_setup_link",
    "quote_contact_reveal",
    "reveal_contacts",
    "search_contacts",
  ]);
});

test("export_prospects refuses without confirmSpend and never calls the saasClient", async () => {
  const saasClient = fakeSaasClient(() => ({ success: true }));
  const { client } = await connect({ mode: "saas", saasClient });

  const result = await client.callTool({
    name: "export_prospects",
    arguments: { jobTitles: ["CTO"], maxRevealCredits: 10 },
  });

  assert.equal(result.isError, true);
  assert.equal(saasClient.calls.length, 0);
});

test("export_prospects calls POST /lusha/export and passes the bucket/key result through unchanged", async () => {
  const saasClient = fakeSaasClient(() => ({
    success: true,
    data: { bucket: "aloapp-handoff", key: "lusha-exports/abc-x.xlsx", recordsExported: 3 },
    providerUsage: { provider: "LUSHA", creditsCharged: 3 },
    usage: { product: "LUSHA", used: 1, limit: 1000 },
    executionId: "exec_1",
  }));
  const { client } = await connect({ mode: "saas", saasClient });

  const result = await client.callTool({
    name: "export_prospects",
    arguments: { confirmSpend: true, jobTitles: ["CTO"], maxRevealCredits: 10 },
  });

  assert.equal(saasClient.calls.length, 1);
  assert.equal(saasClient.calls[0].method, "POST");
  assert.equal(saasClient.calls[0].path, "/lusha/export");
  assert.deepEqual(saasClient.calls[0].body, { jobTitles: ["CTO"], maxRevealCredits: 10 });
  const body = resultJson(result);
  assert.equal(body.data.bucket, "aloapp-handoff");
  assert.equal(body.data.key, "lusha-exports/abc-x.xlsx");
});

test("search_contacts calls POST /lusha/search and passes the response through unchanged", async () => {
  const saasClient = fakeSaasClient(() => ({
    success: true,
    data: { contacts: [{ contactId: "c1", canReveal: [{ field: "EMAILS", credits: 1 }] }] },
    providerUsage: { provider: "LUSHA", creditsCharged: 1 },
    usage: { product: "LUSHA", used: 1, limit: 1000 },
    executionId: "exec_1",
  }));
  const { client } = await connect({ mode: "saas", saasClient });

  const result = await client.callTool({ name: "search_contacts", arguments: { jobTitles: ["CTO"] } });

  assert.equal(saasClient.calls.length, 1);
  assert.equal(saasClient.calls[0].method, "POST");
  assert.equal(saasClient.calls[0].path, "/lusha/search");
  assert.deepEqual(saasClient.calls[0].body, { jobTitles: ["CTO"] });
  const body = resultJson(result);
  assert.equal(body.providerUsage.creditsCharged, 1); // passed through, not recomputed
});

test("get_credit_usage calls GET /lusha/usage", async () => {
  const saasClient = fakeSaasClient(() => ({ success: true, providerUsage: { provider: "LUSHA", creditsAvailable: 948 } }));
  const { client } = await connect({ mode: "saas", saasClient });

  await client.callTool({ name: "get_credit_usage", arguments: {} });

  assert.equal(saasClient.calls.length, 1);
  assert.equal(saasClient.calls[0].method, "GET");
  assert.equal(saasClient.calls[0].path, "/lusha/usage");
});

test("quote_contact_reveal calls quote only - never search or reveal", async () => {
  const saasClient = fakeSaasClient(() => ({
    success: true,
    data: { estimatedCredits: 1, requiresConfirmation: true },
    providerUsage: { provider: "LUSHA", creditsAvailable: 100, estimatedCredits: 1 },
  }));
  const { client } = await connect({ mode: "saas", saasClient });

  await client.callTool({
    name: "quote_contact_reveal",
    arguments: {
      contacts: [{ contactId: "c1", canReveal: [{ field: "EMAILS", credits: 1 }] }],
      requestedFields: ["EMAILS"],
    },
  });

  assert.equal(saasClient.calls.length, 1);
  assert.equal(saasClient.calls[0].path, "/lusha/reveal/quote");
});

test("reveal_contacts requires confirmSpend and maxCredits - a call omitting them fails schema validation before reaching the backend", async () => {
  const saasClient = fakeSaasClient(() => ({ success: true }));
  const { client } = await connect({ mode: "saas", saasClient });

  const result = await client.callTool({
    name: "reveal_contacts",
    arguments: {
      contacts: [{ contactId: "c1", canReveal: [{ field: "EMAILS", credits: 1 }] }],
      requestedFields: ["EMAILS"],
      // confirmSpend/maxCredits deliberately omitted
    },
  });

  assert.equal(result.isError, true);
  assert.match(result.content[0].text, /confirmSpend/);
  assert.equal(saasClient.calls.length, 0); // the backend was never reached
});

test("reveal_contacts forwards confirmSpend/maxCredits as given - the backend, not the MCP, is authoritative", async () => {
  const saasClient = fakeSaasClient(() => ({
    success: true,
    data: { contactsRevealed: 1 },
    providerUsage: { provider: "LUSHA", estimatedCredits: 1, creditsCharged: 1 },
  }));
  const { client } = await connect({ mode: "saas", saasClient });

  await client.callTool({
    name: "reveal_contacts",
    arguments: {
      contacts: [{ contactId: "c1", canReveal: [{ field: "EMAILS", credits: 1 }] }],
      requestedFields: ["EMAILS"],
      confirmSpend: true,
      maxCredits: 5,
    },
  });

  assert.equal(saasClient.calls[0].path, "/lusha/reveal");
  assert.equal(saasClient.calls[0].body.confirmSpend, true);
  assert.equal(saasClient.calls[0].body.maxCredits, 5);
});

test("a structured backend error (e.g. PROVIDER_CREDITS_EXHAUSTED) passes through unchanged as an error result", async () => {
  const saasClient = fakeSaasClient(() => {
    const err = new Error("HTTP 402");
    err.status = 402;
    err.body = { success: false, error: { code: "PROVIDER_CREDITS_EXHAUSTED", message: "not enough credits" }, executionId: "exec_2" };
    throw err;
  });
  const { client } = await connect({ mode: "saas", saasClient });

  const result = await client.callTool({
    name: "reveal_contacts",
    arguments: {
      contacts: [{ contactId: "c1", canReveal: [{ field: "EMAILS", credits: 1 }] }],
      requestedFields: ["EMAILS"],
      confirmSpend: true,
      maxCredits: 5,
    },
  });

  assert.equal(result.isError, true);
  const body = resultJson(result);
  assert.equal(body.error.code, "PROVIDER_CREDITS_EXHAUSTED");
});

test("saas mode never calls fetch directly - every tool goes through the injected saasClient only", async () => {
  let fetchCalled = false;
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => {
    fetchCalled = true;
    throw new Error("fetch must never be called directly in saas mode");
  };
  try {
    const saasClient = fakeSaasClient(() => ({ success: true }));
    const { client } = await connect({ mode: "saas", saasClient });

    await client.callTool({ name: "get_credit_usage", arguments: {} });
    await client.callTool({ name: "search_contacts", arguments: { jobTitles: ["CTO"] } });

    assert.equal(fetchCalled, false);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("saas mode never registers ensure_api_running - no local-process-spawning tool exists in saas mode", async () => {
  const saasClient = fakeSaasClient(() => ({ success: true }));
  const { client } = await connect({ mode: "saas", saasClient });

  const { tools } = await client.listTools();

  assert.ok(!tools.some((t) => t.name === "ensure_api_running"));
  assert.ok(!tools.some((t) => t.name === "lusha_search_prospects"));
});

test("local mode is unaffected - still exposes the original four local tools, not the saas ones", async () => {
  const { client } = await connect({
    mode: "local",
    localApiBaseUrl: "http://localhost:8081",
    jarPath: "/nonexistent.jar",
    javaBin: "/nonexistent/java",
  });

  const { tools } = await client.listTools();
  const names = tools.map((t) => t.name).sort();

  assert.deepEqual(names, ["check_configuration", "ensure_api_running", "lusha_filter_values", "lusha_search_prospects"]);
});
