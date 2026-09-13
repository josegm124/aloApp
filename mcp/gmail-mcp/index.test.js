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

test("regression: exposes exactly the original six tools", async () => {
  const client = await connect(fakeClient(() => ({ success: true })));

  const { tools } = await client.listTools();

  assert.deepEqual(
    tools.map((t) => t.name).sort(),
    ["connect_gmail_account", "disconnect_gmail_account", "get_email", "list_connected_accounts", "list_emails", "search_emails"],
  );
});

test("regression: list_connected_accounts calls GET /gmail/accounts", async () => {
  const backend = fakeClient(() => ({ accounts: [] }));
  const client = await connect(backend);

  await client.callTool({ name: "list_connected_accounts", arguments: {} });

  assert.equal(backend.calls[0].method, "GET");
  assert.equal(backend.calls[0].path, "/gmail/accounts");
});

test("regression: search_emails builds the correct query string", async () => {
  const backend = fakeClient(() => ({ results: [] }));
  const client = await connect(backend);

  await client.callTool({ name: "search_emails", arguments: { subject: "invoice", unread: true } });

  assert.equal(backend.calls[0].path, "/gmail/search?unread=true&subject=invoice");
});

test("regression: disconnect_gmail_account calls DELETE with the encoded accountId", async () => {
  const backend = fakeClient(() => ({ success: true }));
  const client = await connect(backend);

  await client.callTool({ name: "disconnect_gmail_account", arguments: { accountId: "a@example.com" } });

  assert.equal(backend.calls[0].method, "DELETE");
  assert.equal(backend.calls[0].path, "/gmail/accounts/a%40example.com");
});

test("structured backend errors pass through unchanged", async () => {
  const backend = fakeClient(() => {
    const err = new Error("HTTP 409");
    err.status = 409;
    err.body = { success: false, error: { code: "GMAIL_REAUTHORIZATION_REQUIRED" } };
    throw err;
  });
  const client = await connect(backend);

  const result = await client.callTool({ name: "list_emails", arguments: {} });

  assert.equal(result.isError, true);
  assert.equal(resultJson(result).error.code, "GMAIL_REAUTHORIZATION_REQUIRED");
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
    await client.callTool({ name: "list_connected_accounts", arguments: {} });
    assert.equal(fetchCalled, false);
  } finally {
    globalThis.fetch = originalFetch;
  }
});
