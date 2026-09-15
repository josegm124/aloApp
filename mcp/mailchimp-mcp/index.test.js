import { test } from "node:test";
import assert from "node:assert/strict";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { InMemoryTransport } from "@modelcontextprotocol/sdk/inMemory.js";
import { createServer } from "./index.js";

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

test("regression: local mode still exposes exactly the original nine tools", async () => {
  const { client } = await connect({
    mode: "local",
    localApiBaseUrl: "http://localhost:8080",
    jarPath: "/nonexistent.jar",
    javaBin: "/nonexistent/java",
  });

  const { tools } = await client.listTools();
  const names = tools.map((t) => t.name).sort();

  assert.deepEqual(names, [
    "check_configuration",
    "check_job_status",
    "ensure_api_running",
    "export_all_campaigns",
    "export_automation_email",
    "export_single_campaign",
    "import_contacts_from_file",
    "list_automation_emails",
    "list_automation_workflows",
    "search_automations",
  ]);
});

test("regression: saas mode never registers ensure_api_running (no process spawn tool)", async () => {
  const saasClient = fakeSaasClient(() => ({ success: true }));
  const { client } = await connect({ mode: "saas", saasClient });

  const { tools } = await client.listTools();

  assert.ok(!tools.some((t) => t.name === "ensure_api_running"));
});

test("regression: export_single_campaign uses the SaaS Lambda route in saas mode", async () => {
  const saasClient = fakeSaasClient(() => ({ success: true, executionId: "exec_1" }));
  const { client } = await connect({ mode: "saas", saasClient });

  await client.callTool({ name: "export_single_campaign", arguments: { campaignId: "c1" } });

  assert.equal(saasClient.calls[0].path, "/mailchimp/export");
  assert.deepEqual(saasClient.calls[0].body, { campaignId: "c1" });
});

test("regression: export_all_campaigns runs as a background job in saas mode and is pollable", async () => {
  const saasClient = fakeSaasClient(() => ({ success: true, manifest: ["a.xlsx"] }));
  const { client } = await connect({ mode: "saas", saasClient });

  const started = resultJson(await client.callTool({ name: "export_all_campaigns", arguments: {} }));
  assert.equal(started.status, "started");
  assert.ok(started.jobId);

  // job runs async - poll until done.
  let job;
  for (let i = 0; i < 50; i++) {
    job = resultJson(await client.callTool({ name: "check_job_status", arguments: { jobId: started.jobId } }));
    if (job.status !== "running") break;
    await new Promise((r) => setTimeout(r, 5));
  }
  assert.equal(job.status, "done");
  assert.equal(saasClient.calls[0].path, "/mailchimp/export");
});

test("regression: import_contacts_from_file uses the SaaS Lambda route in saas mode", async () => {
  const saasClient = fakeSaasClient(() => ({ success: true }));
  const { client } = await connect({ mode: "saas", saasClient });

  await client.callTool({
    name: "import_contacts_from_file",
    arguments: { filePath: "/tmp/x.xlsx", audienceName: "A", campaignName: "C" },
  });

  assert.equal(saasClient.calls[0].path, "/mailchimp/import");
});

test("D5: import_contacts_from_file accepts s3Bucket/s3Key in place of filePath in saas mode", async () => {
  const saasClient = fakeSaasClient(() => ({ success: true }));
  const { client } = await connect({ mode: "saas", saasClient });

  await client.callTool({
    name: "import_contacts_from_file",
    arguments: { s3Bucket: "aloapp-handoff", s3Key: "lusha-exports/abc-x.xlsx", audienceName: "A", campaignName: "C" },
  });

  assert.equal(saasClient.calls[0].path, "/mailchimp/import");
  assert.deepEqual(saasClient.calls[0].body, {
    s3Bucket: "aloapp-handoff",
    s3Key: "lusha-exports/abc-x.xlsx",
    audienceName: "A",
    campaignName: "C",
  });
});

test("D5: import_contacts_from_file refuses neither filePath nor s3Bucket/s3Key, and never calls the saasClient", async () => {
  const saasClient = fakeSaasClient(() => ({ success: true }));
  const { client } = await connect({ mode: "saas", saasClient });

  const result = await client.callTool({
    name: "import_contacts_from_file",
    arguments: { audienceName: "A", campaignName: "C" },
  });

  assert.equal(result.isError, true);
  assert.equal(saasClient.calls.length, 0);
});

test("D5: import_contacts_from_file refuses both filePath and s3Bucket/s3Key together", async () => {
  const saasClient = fakeSaasClient(() => ({ success: true }));
  const { client } = await connect({ mode: "saas", saasClient });

  const result = await client.callTool({
    name: "import_contacts_from_file",
    arguments: {
      filePath: "/tmp/x.xlsx",
      s3Bucket: "aloapp-handoff",
      s3Key: "lusha-exports/abc-x.xlsx",
      audienceName: "A",
      campaignName: "C",
    },
  });

  assert.equal(result.isError, true);
  assert.equal(saasClient.calls.length, 0);
});

test("regression: automation tools still point at the local-shaped path even in saas mode (pre-existing, unchanged gap)", async () => {
  const saasClient = fakeSaasClient(() => ({ success: true }));
  const { client } = await connect({ mode: "saas", saasClient });

  await client.callTool({ name: "list_automation_workflows", arguments: {} });

  assert.equal(saasClient.calls[0].path, "/api/v1/mailchimp/automations");
});

test("saas mode never calls fetch directly - only the injected saasClient", async () => {
  let fetchCalled = false;
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => {
    fetchCalled = true;
    throw new Error("fetch must never be called directly in saas mode");
  };
  try {
    const saasClient = fakeSaasClient(() => ({ success: true }));
    const { client } = await connect({ mode: "saas", saasClient });
    await client.callTool({ name: "export_single_campaign", arguments: { campaignId: "c1" } });
    assert.equal(fetchCalled, false);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("get_setup_link (Stage 4) is only registered in saas mode", async () => {
  const { client } = await connect({
    mode: "local", localApiBaseUrl: "http://localhost:8080", jarPath: "/nonexistent.jar", javaBin: "/nonexistent/java",
  });
  const { tools } = await client.listTools();
  assert.ok(!tools.some((t) => t.name === "get_setup_link"));
});

test("get_setup_link calls POST /integrations/mailchimp/setup and passes the response through unchanged", async (t) => {
  const saasClient = fakeSaasClient(() => ({ setupUrl: "https://api.example.com/prod/integrations/mailchimp/setup/rawtoken123" }));
  const { client, server } = await connect({ mode: "saas", saasClient });
  t.after(async () => { await client.close(); await server.close(); });

  const result = await client.callTool({ name: "get_setup_link", arguments: {} });

  assert.ok(!result.isError, JSON.stringify(result));
  assert.equal(saasClient.calls[0].method, "POST");
  assert.equal(saasClient.calls[0].path, "/integrations/mailchimp/setup");
  assert.deepEqual(resultJson(result), { setupUrl: "https://api.example.com/prod/integrations/mailchimp/setup/rawtoken123" });
});

test("get_setup_link surfaces ENTITLEMENT_DENIED unchanged, without inventing a credential", async (t) => {
  const body = { success: false, error: { code: "ENTITLEMENT_DENIED", message: "No active MAILCHIMP entitlement for this account." } };
  const saasClient = fakeSaasClient(() => { const error = new Error("backend"); error.body = body; throw error; });
  const { client, server } = await connect({ mode: "saas", saasClient });
  t.after(async () => { await client.close(); await server.close(); });

  const result = await client.callTool({ name: "get_setup_link", arguments: {} });

  assert.equal(result.isError, true);
  assert.deepEqual(resultJson(result), body);
});
