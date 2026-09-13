import { test } from "node:test";
import assert from "node:assert/strict";
import { mkdtempSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { InMemoryTransport } from "@modelcontextprotocol/sdk/inMemory.js";
import { createServer as lusha } from "../lusha-mcp/index.js";
import { createServer as gmail } from "../gmail-mcp/index.js";
import { createServer as mailchimp } from "../mailchimp-mcp/index.js";
import { createAloAppApiClient } from "../shared/aloapp-api-client.js";

const adapters = [
  { name: "lusha", create: client => lusha({ mode: "saas", saasClient: client }), tool: "get_credit_usage", args: {} },
  { name: "gmail", create: client => gmail({ client }), tool: "list_connected_accounts", args: {} },
  { name: "mailchimp", create: client => mailchimp({ mode: "saas", saasClient: client }), tool: "export_single_campaign", args: { campaignId: "c1" } },
];

for (const adapter of adapters) {
  for (const invalid of [false, true]) {
    test(adapter.name + " real shared client through MCP: " + (invalid ? "reauthentication error" : "401, refresh, retry"), async (t) => {
      let refreshes = 0;
      const calls = [];
      t.mock.method(globalThis, "fetch", async (url, init) => {
        calls.push(url);
        assert.ok(url.startsWith("https://aloapp.example.test/prod/"));
        if (url.endsWith("/auth/refresh")) {
          refreshes++;
          assert.equal(JSON.parse(init.body).refreshToken, adapter.name + "-R1");
          return invalid ? new Response("{}", { status: 401 }) :
            new Response(JSON.stringify({ accessToken: adapter.name + "-A2", refreshToken: adapter.name + "-R2" }));
        }
        return init.headers.Authorization.endsWith("-A1") ? new Response("{}", { status: 401 }) :
          new Response(JSON.stringify({ success: true, executionId: "e1", providerUsage: { creditsCharged: 0 } }));
      });
      const backend = createAloAppApiClient({ serverName: adapter.name, apiBaseUrl: "https://aloapp.example.test/prod",
        accessToken: adapter.name + "-A1", refreshToken: adapter.name + "-R1",
        cacheDir: mkdtempSync(join(tmpdir(), "aloapp-adapter-test-")) });
      const server = adapter.create(backend);
      const [ct, st] = InMemoryTransport.createLinkedPair();
      const client = new Client({ name: "integration-test", version: "1.0.0" });
      t.after(async () => { await client.close(); await server.close(); });
      await Promise.all([server.connect(st), client.connect(ct)]);
      const result = await client.callTool({ name: adapter.tool, arguments: adapter.args });
      const output = JSON.stringify(result);
      assert.ok(!output.includes(adapter.name + "-R"));
      assert.ok(!output.includes(adapter.name + "-A"));
      assert.equal(refreshes, 1);
      if (invalid) {
        assert.equal(result.isError, true);
        assert.match(output, /SESSION_REAUTHENTICATION_REQUIRED/);
        await client.callTool({ name: adapter.tool, arguments: adapter.args });
        assert.equal(refreshes, 1);
        assert.equal(calls.length, 2);
      } else {
        assert.equal(JSON.parse(result.content[0].text).executionId, "e1");
        assert.equal(calls.length, 3);
      }
    });
  }
}
