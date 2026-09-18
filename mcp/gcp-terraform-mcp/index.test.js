import { test } from "node:test";
import assert from "node:assert/strict";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { InMemoryTransport } from "@modelcontextprotocol/sdk/inMemory.js";
import { createServer } from "./index.js";

async function connect(client) {
  const server = createServer({ client });
  const [clientTransport, serverTransport] = InMemoryTransport.createLinkedPair();
  const mcpClient = new Client({ name: "test-client", version: "1.0.0" });
  await Promise.all([server.connect(serverTransport), mcpClient.connect(clientTransport)]);
  return mcpClient;
}

function fakeClient(handler) {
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

test("exposes exactly the three tools", async () => {
  const client = await connect(fakeClient(() => ({ success: true })));

  const { tools } = await client.listTools();

  assert.deepEqual(
    tools.map((t) => t.name).sort(),
    ["get_supported_gcp_services", "validate_gcp_infrastructure_request", "validate_generated_terraform"].sort(),
  );
});

test("get_supported_gcp_services calls GET /gcp-terraform/services with no body", async () => {
  const backend = fakeClient(() => ({ success: true, data: { catalogVersion: "v1", services: [] } }));
  const client = await connect(backend);

  await client.callTool({ name: "get_supported_gcp_services", arguments: {} });

  assert.equal(backend.calls[0].method, "GET");
  assert.equal(backend.calls[0].path, "/gcp-terraform/services");
});

test("validate_gcp_infrastructure_request posts detectedServices and confirmedValues unchanged", async () => {
  const backend = fakeClient(() => ({ success: true, data: { status: "INCOMPLETE" } }));
  const client = await connect(backend);

  await client.callTool({
    name: "validate_gcp_infrastructure_request",
    arguments: { intentSummary: "a bucket", detectedServices: ["storage.bucket"], confirmedValues: { "common.region": "us-central1" } },
  });

  assert.equal(backend.calls[0].method, "POST");
  assert.equal(backend.calls[0].path, "/gcp-terraform/validate-request");
  assert.deepEqual(backend.calls[0].body, {
    intentSummary: "a bucket",
    detectedServices: ["storage.bucket"],
    confirmedValues: { "common.region": "us-central1" },
  });
});

test("validate_generated_terraform posts the exact file contents and matched services", async () => {
  const backend = fakeClient(() => ({ success: true, data: { status: "VALID", canDeliverToUser: true, errors: [], warnings: [] } }));
  const client = await connect(backend);

  await client.callTool({
    name: "validate_generated_terraform",
    arguments: {
      terraformFiles: { "bucket.tf": 'resource "google_storage_bucket" "assets" {}' },
      matchedServices: ["storage.bucket"],
      confirmedValues: { "storage.bucket_name": "acme-assets" },
    },
  });

  assert.equal(backend.calls[0].method, "POST");
  assert.equal(backend.calls[0].path, "/gcp-terraform/validate-terraform");
  assert.deepEqual(backend.calls[0].body.terraformFiles, { "bucket.tf": 'resource "google_storage_bucket" "assets" {}' });
  assert.deepEqual(backend.calls[0].body.matchedServices, ["storage.bucket"]);
});

test("structured backend errors pass through unchanged", async () => {
  const backend = fakeClient(() => {
    const err = new Error("HTTP 403");
    err.status = 403;
    err.body = { success: false, error: { code: "ENTITLEMENT_DENIED" } };
    throw err;
  });
  const client = await connect(backend);

  const result = await client.callTool({ name: "get_supported_gcp_services", arguments: {} });

  assert.equal(result.isError, true);
  assert.equal(resultJson(result).error.code, "ENTITLEMENT_DENIED");
});

test("never calls fetch directly - only the injected client", async () => {
  let fetchCalled = false;
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => {
    fetchCalled = true;
    throw new Error("fetch must never be called directly");
  };
  try {
    const client = await connect(fakeClient(() => ({ success: true })));
    await client.callTool({ name: "get_supported_gcp_services", arguments: {} });
    assert.equal(fetchCalled, false);
  } finally {
    globalThis.fetch = originalFetch;
  }
});
