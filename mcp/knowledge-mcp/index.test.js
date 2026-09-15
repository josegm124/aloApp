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

test("local mode is unaffected - still exposes the original three local tools, not the saas ones", async () => {
  const { client } = await connect({
    mode: "local",
    localApiBaseUrl: "http://localhost:8081",
    jarPath: "/nonexistent.jar",
    javaBin: "/nonexistent/java",
  });

  const { tools } = await client.listTools();
  const names = tools.map((t) => t.name).sort();

  assert.deepEqual(names, ["check_configuration", "ensure_api_running", "search_knowledge"]);
});

test("saas mode exposes exactly the five approved Meeting tools", async () => {
  const saasClient = fakeSaasClient(() => ({ success: true }));
  const { client } = await connect({ mode: "saas", saasClient });

  const { tools } = await client.listTools();
  const names = tools.map((t) => t.name).sort();

  assert.deepEqual(names, ["ask", "delete_document", "get_document_status", "list_documents", "upload_document"]);
});

test("saas mode never registers ensure_api_running - no local-process-spawning tool exists in saas mode", async () => {
  const saasClient = fakeSaasClient(() => ({ success: true }));
  const { client } = await connect({ mode: "saas", saasClient });

  const { tools } = await client.listTools();

  assert.ok(!tools.some((t) => t.name === "ensure_api_running"));
});

test("saas mode never calls fetch directly for aloApp API calls - only the injected saasClient", async () => {
  let fetchCalled = false;
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async (url) => {
    // upload_document's second step (the presigned PUT) is the one legitimate direct-fetch path -
    // this test only exercises the aloApp-API-calling tools, which must never touch fetch at all.
    fetchCalled = true;
    throw new Error("fetch must never be called directly for an aloApp API route in saas mode");
  };
  try {
    const saasClient = fakeSaasClient(() => ({ success: true, data: [] }));
    const { client } = await connect({ mode: "saas", saasClient });

    await client.callTool({ name: "list_documents", arguments: {} });
    await client.callTool({ name: "get_document_status", arguments: { documentId: "d1" } });
    await client.callTool({ name: "delete_document", arguments: { documentId: "d1" } });
    await client.callTool({ name: "ask", arguments: { question: "q" } });

    assert.equal(fetchCalled, false);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("list_documents calls GET /meeting/documents and passes the response through unchanged", async () => {
  const saasClient = fakeSaasClient(() => ({
    success: true,
    data: [{ documentId: "d1", filename: "notes.txt", status: "READY", chunkCount: 3 }],
  }));
  const { client } = await connect({ mode: "saas", saasClient });

  const result = await client.callTool({ name: "list_documents", arguments: {} });

  assert.equal(saasClient.calls.length, 1);
  assert.equal(saasClient.calls[0].method, "GET");
  assert.equal(saasClient.calls[0].path, "/meeting/documents");
  const body = resultJson(result);
  assert.equal(body.data[0].documentId, "d1");
});

test("get_document_status calls GET /meeting/documents/{documentId} with the id URL-encoded", async () => {
  const saasClient = fakeSaasClient(() => ({ success: true, data: { documentId: "doc with spaces", status: "PENDING" } }));
  const { client } = await connect({ mode: "saas", saasClient });

  await client.callTool({ name: "get_document_status", arguments: { documentId: "doc with spaces" } });

  assert.equal(saasClient.calls[0].method, "GET");
  assert.equal(saasClient.calls[0].path, "/meeting/documents/doc%20with%20spaces");
});

test("delete_document calls DELETE /meeting/documents/{documentId}", async () => {
  const saasClient = fakeSaasClient(() => ({ success: true, data: { documentId: "d1", deleted: true } }));
  const { client } = await connect({ mode: "saas", saasClient });

  await client.callTool({ name: "delete_document", arguments: { documentId: "d1" } });

  assert.equal(saasClient.calls[0].method, "DELETE");
  assert.equal(saasClient.calls[0].path, "/meeting/documents/d1");
});

test("ask calls POST /meeting/ask and passes the response through unchanged", async () => {
  const saasClient = fakeSaasClient(() => ({
    success: true,
    data: { answer: "the answer", sources: [], model: "claude-haiku-4-5", inputTokens: 10, outputTokens: 5 },
    usage: { product: "MEETING", used: 1, limit: 200 },
    executionId: "exec_1",
  }));
  const { client } = await connect({ mode: "saas", saasClient });

  const result = await client.callTool({ name: "ask", arguments: { question: "what did we decide?" } });

  assert.equal(saasClient.calls[0].method, "POST");
  assert.equal(saasClient.calls[0].path, "/meeting/ask");
  assert.deepEqual(saasClient.calls[0].body, { question: "what did we decide?" });
  const body = resultJson(result);
  assert.equal(body.data.answer, "the answer");
});

test("upload_document reads the local file, registers it, PUTs the bytes to the presigned URL, and reports PENDING", async (t) => {
  const fs = await import("node:fs/promises");
  const os = await import("node:os");
  const path = await import("node:path");

  const tmpDir = await fs.mkdtemp(path.join(os.tmpdir(), "knowledge-mcp-upload-test-"));
  const filePath = path.join(tmpDir, "notes.txt");
  await fs.writeFile(filePath, "meeting notes content");
  t.after(() => fs.rm(tmpDir, { recursive: true, force: true }));

  let putCalled = false;
  let putBody;
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async (url, options) => {
    assert.equal(url, "https://fake-upload.example/d1");
    assert.equal(options.method, "PUT");
    putCalled = true;
    putBody = options.body;
    return new Response(null, { status: 200 });
  };

  try {
    const saasClient = fakeSaasClient(() => ({
      success: true,
      data: { documentId: "d1", uploadUrl: "https://fake-upload.example/d1", uploadMethod: "PUT" },
    }));
    const { client } = await connect({ mode: "saas", saasClient });

    const result = await client.callTool({ name: "upload_document", arguments: { filePath } });

    assert.equal(saasClient.calls[0].method, "POST");
    assert.equal(saasClient.calls[0].path, "/meeting/documents");
    assert.deepEqual(saasClient.calls[0].body, { filename: "notes.txt" });
    assert.equal(putCalled, true);
    assert.equal(Buffer.from(putBody).toString(), "meeting notes content");

    const body = resultJson(result);
    assert.equal(body.documentId, "d1");
    assert.equal(body.status, "PENDING");
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("upload_document reports an error (without crashing) if the presigned PUT fails", async (t) => {
  const fs = await import("node:fs/promises");
  const os = await import("node:os");
  const path = await import("node:path");

  const tmpDir = await fs.mkdtemp(path.join(os.tmpdir(), "knowledge-mcp-upload-test-"));
  const filePath = path.join(tmpDir, "notes.txt");
  await fs.writeFile(filePath, "content");
  t.after(() => fs.rm(tmpDir, { recursive: true, force: true }));

  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => new Response(null, { status: 500 });

  try {
    const saasClient = fakeSaasClient(() => ({
      success: true,
      data: { documentId: "d1", uploadUrl: "https://fake-upload.example/d1", uploadMethod: "PUT" },
    }));
    const { client } = await connect({ mode: "saas", saasClient });

    const result = await client.callTool({ name: "upload_document", arguments: { filePath } });

    assert.equal(result.isError, true);
  } finally {
    globalThis.fetch = originalFetch;
  }
});
