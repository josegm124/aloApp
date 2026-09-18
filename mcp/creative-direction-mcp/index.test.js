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

test("exposes exactly the one tool", async () => {
  const client = await connect(fakeClient(() => ({ success: true })));

  const { tools } = await client.listTools();

  assert.deepEqual(
    tools.map((t) => t.name),
    ["get_creative_framework"],
  );
});

test("tool description tells the LLM what to do when the required capability is unavailable", async () => {
  const client = await connect(fakeClient(() => ({ success: true })));

  const { tools } = await client.listTools();

  const description = tools[0].description;
  assert.match(description, /capabilityFallback/);
  assert.match(description, /INFORM_USER_AND_STOP_GENERATION/);
  assert.match(description, /never claim to have generated/);
});

test("a capabilityFallback contract from the backend passes through to the LLM unchanged", async () => {
  const backend = fakeClient(() => ({
    success: true,
    data: {
      requiredCapability: "IMAGE_GENERATION_OR_DESIGN_TOOL",
      capabilityFallback: { whenUnavailable: "INFORM_USER_AND_STOP_GENERATION", allowFakeGeneration: false, allowTextOnlySubstituteAsFinalAsset: false },
    },
  }));
  const client = await connect(backend);

  const result = await client.callTool({ name: "get_creative_framework", arguments: { sector: "HEALTH", channel: "WEB" } });

  const parsed = resultJson(result);
  assert.deepEqual(parsed.data.capabilityFallback, {
    whenUnavailable: "INFORM_USER_AND_STOP_GENERATION",
    allowFakeGeneration: false,
    allowTextOnlySubstituteAsFinalAsset: false,
  });
});

test("get_creative_framework posts sector/channel/assetType and userExplicitChoices unchanged", async () => {
  const backend = fakeClient(() => ({ success: true, data: { sector: "CYBERSECURITY" } }));
  const client = await connect(backend);

  await client.callTool({
    name: "get_creative_framework",
    arguments: {
      sector: "CYBERSECURITY",
      channel: "LINKEDIN",
      assetType: "STATIC_IMAGE",
      userExplicitChoices: { colors: ["#112233"], fonts: ["Futura"] },
      contentIntent: "Announce a new product launch",
    },
  });

  assert.equal(backend.calls[0].method, "POST");
  assert.equal(backend.calls[0].path, "/creative-direction/framework");
  assert.equal(backend.calls[0].body.sector, "CYBERSECURITY");
  assert.equal(backend.calls[0].body.channel, "LINKEDIN");
  assert.deepEqual(backend.calls[0].body.userExplicitChoices, { colors: ["#112233"], fonts: ["Futura"] });
});

test("rejects an unsupported sector before ever calling the backend", async () => {
  const backend = fakeClient(() => ({ success: true }));
  const client = await connect(backend);

  const result = await client.callTool({ name: "get_creative_framework", arguments: { sector: "FINANCE", channel: "LINKEDIN" } });

  assert.equal(result.isError, true);
  assert.equal(backend.calls.length, 0);
});

test("assetType is optional - omitting it still calls the backend", async () => {
  const backend = fakeClient(() => ({ success: true, data: {} }));
  const client = await connect(backend);

  await client.callTool({ name: "get_creative_framework", arguments: { sector: "HEALTH", channel: "WEB" } });

  assert.equal(backend.calls[0].body.assetType, undefined);
});

test("structured backend errors pass through unchanged", async () => {
  const backend = fakeClient(() => {
    const err = new Error("HTTP 403");
    err.status = 403;
    err.body = { success: false, error: { code: "ENTITLEMENT_DENIED" } };
    throw err;
  });
  const client = await connect(backend);

  const result = await client.callTool({ name: "get_creative_framework", arguments: { sector: "ART_CULTURE", channel: "INSTAGRAM" } });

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
    await client.callTool({ name: "get_creative_framework", arguments: { sector: "HEALTH", channel: "WEB" } });
    assert.equal(fetchCalled, false);
  } finally {
    globalThis.fetch = originalFetch;
  }
});
