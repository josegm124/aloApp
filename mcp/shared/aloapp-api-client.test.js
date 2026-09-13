import { test } from "node:test";
import assert from "node:assert/strict";
import { mkdtempSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { createAloAppApiClient, AloAppAuthExpiredError } from "./aloapp-api-client.js";

test("SaaS rejects HTTP, loopback and credential-bearing base URLs before any request", (t) => {
  let calls = 0;
  t.mock.method(globalThis, "fetch", async () => { calls++; });
  for (const apiBaseUrl of ["http://api", "https://localhost", "https://127.0.0.1", "https://[::1]",
    "https://user:secret@api", "https://api?key=secret", "https://api#fragment", "invalid"]) {
    assert.throws(() => createAloAppApiClient({ serverName: "lusha", apiBaseUrl, refreshToken: "R1", cacheDir: tempDir() }), /HTTPS/);
  }
  assert.equal(calls, 0);
});

test("normalizes base URL and forbids redirects on product and refresh calls", async (t) => {
  const urls = [];
  t.mock.method(globalThis, "fetch", async (url, init) => {
    urls.push(url);
    assert.equal(init.redirect, "error");
    if (url.endsWith("/auth/refresh")) return new Response(JSON.stringify({ accessToken: "A2", refreshToken: "R2" }));
    return new Response("{}", { status: urls.length === 1 ? 401 : 200 });
  });
  const client = createAloAppApiClient({ serverName: "lusha", apiBaseUrl: "https://api/prod/", accessToken: "A1", refreshToken: "R1", cacheDir: tempDir() });
  await client.call("GET", "/lusha/usage");
  assert.deepEqual(urls, ["https://api/prod/lusha/usage", "https://api/prod/api/v1/auth/refresh", "https://api/prod/lusha/usage"]);
});

test("cache-only startup and missing access token perform at most one refresh", async (t) => {
  const dir = tempDir();
  createAloAppApiClient({ serverName: "lusha", apiBaseUrl: "https://api", refreshToken: "R1", cacheDir: dir });
  let refreshes = 0;
  let products = 0;
  t.mock.method(globalThis, "fetch", async (url) => {
    if (url.endsWith("/auth/refresh")) {
      refreshes++;
      return new Response(JSON.stringify({ accessToken: "A2", refreshToken: "R2" }));
    }
    products++;
    return new Response("{}", { status: 401 });
  });
  const restarted = createAloAppApiClient({ serverName: "lusha", apiBaseUrl: "https://api", cacheDir: dir });
  await assert.rejects(restarted.call("GET", "/lusha/usage"), { status: 401 });
  assert.equal(refreshes, 1);
  assert.equal(products, 1);
});

test("parallel 401s, including a late one, use the one rotated token", async (t) => {
  let refreshes = 0;
  let firstRetry;
  const retried = new Promise(resolve => { firstRetry = resolve; });
  let expiredCalls = 0;
  t.mock.method(globalThis, "fetch", async (url, init) => {
    if (url.endsWith("/auth/refresh")) {
      refreshes++;
      return new Response(JSON.stringify({ accessToken: "A2", refreshToken: "R2" }));
    }
    if (init.headers.Authorization === "Bearer A1") {
      if (++expiredCalls === 2) await retried;
      return new Response("{}", { status: 401 });
    }
    assert.equal(init.headers.Authorization, "Bearer A2");
    firstRetry();
    return new Response('{"success":true}');
  });
  const client = createAloAppApiClient({ serverName: "lusha", apiBaseUrl: "https://api", accessToken: "A1", refreshToken: "R1", cacheDir: tempDir() });
  const results = await Promise.all([client.call("GET", "/lusha/usage"), client.call("GET", "/lusha/usage")]);
  assert.ok(results.every(result => result.success));
  assert.equal(refreshes, 1);
});

test("403 is never refreshed; sensitive reflected auth fields and token values are redacted", async (t) => {
  let calls = 0;
  const logs = [];
  t.mock.method(console, "log", (...args) => logs.push(args));
  t.mock.method(console, "error", (...args) => logs.push(args));
  t.mock.method(globalThis, "fetch", async () => {
    calls++;
    return new Response(JSON.stringify({ error: { code: "ENTITLEMENT_DENIED", message: "reflected secret-access" },
      refreshToken: "secret-refresh", authorization: "anything" }), { status: 403 });
  });
  const client = createAloAppApiClient({ serverName: "lusha", apiBaseUrl: "https://api", accessToken: "secret-access", refreshToken: "secret-refresh", cacheDir: tempDir() });
  await assert.rejects(client.call("GET", "/lusha/usage"), error => {
    assert.equal(error.body.error.code, "ENTITLEMENT_DENIED");
    assert.ok(!JSON.stringify(error).includes("secret-access"));
    assert.ok(!JSON.stringify(error).includes("secret-refresh"));
    return true;
  });
  assert.equal(calls, 1);
  assert.deepEqual(logs, []);
});

test("product requests cannot target auth or another origin", async () => {
  const client = createAloAppApiClient({ serverName: "lusha", apiBaseUrl: "https://api", accessToken: "A1", refreshToken: "R1", cacheDir: tempDir() });
  for (const path of ["https://provider/api", "//provider/api", "/api/v1/auth/refresh", "/lusha/../api/v1/auth/refresh"]) {
    await assert.rejects(client.call("GET", path), /Invalid aloApp product API path/);
  }
});

function tempDir() {
  return mkdtempSync(join(tmpdir(), "aloapp-client-test-"));
}

test("a valid access token is used without ever calling refresh", async (t) => {
  const calls = [];
  t.mock.method(globalThis, "fetch", async (url, init) => {
    calls.push({ url, init });
    return new Response(JSON.stringify({ success: true }), { status: 200 });
  });

  const client = createAloAppApiClient({
    serverName: "lusha",
    apiBaseUrl: "https://api",
    accessToken: "access1",
    refreshToken: "refresh1",
    cacheDir: tempDir(),
  });

  const result = await client.call("GET", "/lusha/usage");

  assert.deepEqual(result, { success: true });
  assert.equal(calls.length, 1);
  assert.equal(calls[0].init.headers.Authorization, "Bearer access1");
});

test("a 401 triggers exactly one refresh and exactly one retry, with the rotated token", async (t) => {
  const calls = [];
  t.mock.method(globalThis, "fetch", async (url, init) => {
    calls.push({ url, method: init.method, auth: init.headers.Authorization, body: init.body });
    if (url === "https://api/api/v1/auth/refresh") {
      return new Response(JSON.stringify({ accessToken: "access2", refreshToken: "refresh2" }), { status: 200 });
    }
    if (init.headers.Authorization === "Bearer access1") {
      return new Response("{}", { status: 401 });
    }
    return new Response(JSON.stringify({ success: true, data: "ok" }), { status: 200 });
  });

  const client = createAloAppApiClient({
    serverName: "lusha",
    apiBaseUrl: "https://api",
    accessToken: "access1",
    refreshToken: "refresh1",
    cacheDir: tempDir(),
  });

  const result = await client.call("POST", "/lusha/search", { jobTitles: ["CTO"] });

  assert.deepEqual(result, { success: true, data: "ok" });
  // original attempt, refresh, retry - never more than that.
  assert.equal(calls.length, 3);
  assert.equal(calls[0].auth, "Bearer access1");
  assert.equal(calls[1].url, "https://api/api/v1/auth/refresh");
  assert.equal(calls[2].auth, "Bearer access2"); // the retry used the rotated token
  assert.equal(calls[2].method, "POST");
  assert.deepEqual(JSON.parse(calls[2].body), { jobTitles: ["CTO"] }); // same request body, resent
});

test("a failed refresh does not loop - exactly one refresh attempt, then AloAppAuthExpiredError", async (t) => {
  const calls = [];
  t.mock.method(globalThis, "fetch", async (url, init) => {
    calls.push(url);
    if (url === "https://api/api/v1/auth/refresh") {
      return new Response("{}", { status: 401 });
    }
    return new Response("{}", { status: 401 });
  });

  const client = createAloAppApiClient({
    serverName: "lusha",
    apiBaseUrl: "https://api",
    accessToken: "access1",
    refreshToken: "refresh1",
    cacheDir: tempDir(),
  });

  await assert.rejects(() => client.call("GET", "/lusha/usage"), AloAppAuthExpiredError);
  // original attempt + one refresh attempt - no second refresh, no infinite loop.
  assert.equal(calls.length, 2);
});

test("a second 401 after the retry surfaces as a normal HTTP error, not another refresh", async (t) => {
  let fetchCalls = 0;
  let refreshCalls = 0;
  t.mock.method(globalThis, "fetch", async (url, init) => {
    if (url === "https://api/api/v1/auth/refresh") {
      refreshCalls++;
      return new Response(JSON.stringify({ accessToken: "access2", refreshToken: "refresh2" }), { status: 200 });
    }
    fetchCalls++;
    return new Response(JSON.stringify({ error: { code: "ENTITLEMENT_DENIED" } }), { status: 401 });
  });

  const client = createAloAppApiClient({
    serverName: "lusha",
    apiBaseUrl: "https://api",
    accessToken: "access1",
    refreshToken: "refresh1",
    cacheDir: tempDir(),
  });

  await assert.rejects(
    () => client.call("GET", "/lusha/usage"),
    (err) => {
      assert.equal(err.status, 401);
      assert.deepEqual(err.body, { error: { code: "ENTITLEMENT_DENIED" } });
      return true;
    },
  );
  assert.equal(refreshCalls, 1); // refreshed once, never again
  assert.equal(fetchCalls, 2); // original + one retry, then it gives up
});

test("never sends the aloApp token anywhere but apiBaseUrl - the client has no concept of a provider URL", async (t) => {
  t.mock.method(globalThis, "fetch", async (url, init) => {
    assert.ok(url.startsWith("https://api"), `unexpected fetch target: ${url}`);
    return new Response("{}", { status: 200 });
  });

  const client = createAloAppApiClient({
    serverName: "lusha",
    apiBaseUrl: "https://api",
    accessToken: "access1",
    refreshToken: "refresh1",
    cacheDir: tempDir(),
  });

  await client.call("GET", "/lusha/usage");
});
