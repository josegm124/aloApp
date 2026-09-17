import { test } from "node:test";
import assert from "node:assert/strict";
import { mkdtempSync, readFileSync, writeFileSync, statSync, unlinkSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { spawnSync } from "node:child_process";
import { AloAppAuthSession, AloAppAuthExpiredError } from "./aloapp-auth-session.js";

const tempDir = () => mkdtempSync(join(tmpdir(), "aloapp-session-test-"));
const make = (dir, access = "access1", refresh = "refresh1", options) =>
  new AloAppAuthSession("lusha", "https://api", access, refresh, dir, options);
const rotatedResponse = () => new Response(JSON.stringify({ accessToken: "access2", refreshToken: "refresh2" }));

test("refresh timeout invalidates the session durably without retry", async (t) => {
  const dir = tempDir();
  const session = make(dir, "access1", "refresh1", { refreshTimeoutMs: 10 });
  let calls = 0;
  t.mock.method(globalThis, "fetch", async (_url, init) => {
    calls++;
    return new Promise((_resolve, reject) => {
      init.signal.addEventListener("abort", () => reject(init.signal.reason), { once: true });
    });
  });
  // AbortSignal.timeout is unref'ed; keep the test process alive until its assertion finishes.
  const guard = setTimeout(() => {}, 1000);
  try { await assert.rejects(session.refresh(), AloAppAuthExpiredError); }
  finally { clearTimeout(guard); }
  assert.equal(calls, 1);
  assert.throws(() => make(dir), AloAppAuthExpiredError);
});

test("requires bootstrap only when no authoritative cache exists", () => {
  assert.throws(() => make(tempDir(), "access1", ""), AloAppAuthExpiredError);
  const dir = tempDir();
  make(dir);
  assert.equal(make(dir, undefined, undefined).getAccessToken(), "access1");
  const withoutEnv = new AloAppAuthSession("lusha", "https://api", undefined, undefined, dir);
  assert.equal(withoutEnv.getAccessToken(), "access1");
});

test("first run persists only aloApp state with restrictive permissions", () => {
  const session = make(tempDir());
  const cached = JSON.parse(readFileSync(session.cachePath, "utf8"));
  assert.deepEqual(cached, { version: 1, status: "active", accessToken: "access1", refreshToken: "refresh1" });
  if (process.platform !== "win32") {
    assert.equal(statSync(session.cachePath).mode & 0o777, 0o600);
    assert.equal(statSync(session.store.directory).mode & 0o777, 0o700);
  }
});

test("valid cache wins even when bootstrap configuration changes", async (t) => {
  const dir = tempDir();
  const first = make(dir);
  t.mock.method(globalThis, "fetch", rotatedResponse);
  await first.refresh();
  const restarted = make(dir, "different-access", "different-bootstrap");
  assert.equal(restarted.getAccessToken(), "access2");
  assert.equal(restarted.refreshToken, "refresh2");
});

test("refresh rotates and persists; response metadata cannot add provider credentials", async (t) => {
  const session = make(tempDir());
  t.mock.method(globalThis, "fetch", async (url, init) => {
    assert.equal(url, "https://api/api/v1/auth/refresh");
    assert.equal(init.redirect, "error");
    assert.deepEqual(JSON.parse(init.body), { refreshToken: "refresh1" });
    return new Response(JSON.stringify({ accessToken: "access2", refreshToken: "refresh2", providerApiKey: "must-not-persist" }));
  });
  await session.refresh();
  const cached = readFileSync(session.cachePath, "utf8");
  assert.equal(JSON.parse(cached).refreshToken, "refresh2");
  assert.ok(!cached.includes("must-not-persist"));
});

for (const code of ["EXPIRED", "REVOKED", "REUSE_DETECTED", "NOT_FOUND"]) {
  test("refresh rejection " + code + " persists invalidation and cannot retry or bootstrap on restart", async (t) => {
    const dir = tempDir();
    const session = make(dir);
    let calls = 0;
    t.mock.method(globalThis, "fetch", async () => {
      calls++;
      return new Response(JSON.stringify({ code: "INVALID_REFRESH_TOKEN_" + code }), { status: 401 });
    });
    await assert.rejects(session.refresh(), { code: "SESSION_REAUTHENTICATION_REQUIRED" });
    await assert.rejects(session.refresh(), AloAppAuthExpiredError);
    assert.throws(() => make(dir), AloAppAuthExpiredError);
    assert.equal(calls, 1);
    assert.deepEqual(JSON.parse(readFileSync(session.cachePath, "utf8")),
      { version: 1, status: "reauthentication_required" });
  });
}

for (const damaged of ["{bad", "null", "{}", '{"version":1,"status":"refreshing"}',
  '{"version":1,"status":"active","refreshToken":123}']) {
  test("unusable cache blocks bootstrap: " + damaged, () => {
    const dir = tempDir();
    const session = make(dir);
    writeFileSync(session.cachePath, damaged);
    assert.throws(() => make(dir), AloAppAuthExpiredError);
  });
}

test("missing file in an initialized namespace never replays bootstrap", () => {
  const dir = tempDir();
  const session = make(dir);
  unlinkSync(session.cachePath); // Test fixture only.
  assert.throws(() => make(dir), AloAppAuthExpiredError);
});

for (const corrupt of ["{not valid json", "", "null", "42", '"a string"', "[]", "{}",
  JSON.stringify({ version: 1, status: "active" }), // missing refreshToken
  JSON.stringify({ version: 2, status: "active", refreshToken: "refresh1" }), // wrong version
]) {
  test("release hardening §5: a corrupt/malformed session cache fails closed into reauthentication, never a raw crash: " + JSON.stringify(corrupt), () => {
    const dir = tempDir();
    const session = make(dir);
    writeFileSync(session.cachePath, corrupt, "utf8"); // Simulates disk corruption/external tampering.
    assert.throws(() => make(dir), AloAppAuthExpiredError);
  });
}

test("a new session identity accepts a fresh independent family after invalidation", () => {
  const dir = tempDir();
  make(dir).invalidate();
  const fresh = make(dir, "fresh-access", "fresh-family", { sessionId: "lusha-new-login" });
  assert.equal(fresh.getAccessToken(), "fresh-access");
});

for (const response of [null, {}, { accessToken: "access2" },
  { accessToken: 42, refreshToken: "refresh2" }, { accessToken: "access2", refreshToken: "refresh1" },
  { accessToken: "access2", refreshToken: "refresh2", accessTokenExpiresAt: "invalid" }]) {
  test("invalid refresh response is terminal: " + JSON.stringify(response), async (t) => {
    const dir = tempDir();
    const session = make(dir);
    t.mock.method(globalThis, "fetch", async () => new Response(JSON.stringify(response)));
    await assert.rejects(session.refresh(), AloAppAuthExpiredError);
    assert.throws(() => make(dir), AloAppAuthExpiredError);
  });
}

test("ambiguous network failure cannot replay the submitted refresh after restart", async (t) => {
  const dir = tempDir();
  const session = make(dir);
  t.mock.method(globalThis, "fetch", async () => { throw new Error("transport includes refresh1"); });
  await assert.rejects(session.refresh(), error => {
    assert.ok(!error.message.includes("refresh1"));
    return error.code === "SESSION_REAUTHENTICATION_REQUIRED";
  });
  assert.throws(() => make(dir), AloAppAuthExpiredError);
});

test("in-process refresh coalesces concurrent calls and ignores late failures of an old generation", async (t) => {
  const session = make(tempDir());
  let calls = 0;
  let release;
  t.mock.method(globalThis, "fetch", async () => {
    calls++;
    await new Promise(resolve => { release = resolve; });
    return rotatedResponse();
  });
  const pending = [session.refresh(0), session.refresh(0), session.refresh(0)];
  assert.equal(calls, 1);
  release();
  assert.deepEqual(await Promise.all(pending), ["access2", "access2", "access2"]);
  assert.equal(await session.refresh(0), "access2");
  assert.equal(calls, 1);
});

test("interrupted rotation remains terminal when post-response persistence also fails", async (t) => {
  let state = { version: 1, status: "active", accessToken: "access1", refreshToken: "refresh1" };
  let writes = 0;
  const store = {
    load: () => state,
    save: value => { if (++writes > 1) throw new Error("disk full"); state = value; },
  };
  const session = make(undefined, undefined, undefined, { store });
  t.mock.method(globalThis, "fetch", rotatedResponse);
  await assert.rejects(session.refresh(), AloAppAuthExpiredError);
  assert.equal(state.status, "refreshing");
  assert.throws(() => make(undefined, undefined, undefined, { store }), AloAppAuthExpiredError);
});

test("failure to persist the preflight marker prevents any refresh request", async (t) => {
  let calls = 0;
  const store = {
    load: () => ({ version: 1, status: "active", refreshToken: "refresh1" }),
    save: () => { throw new Error("unwritable"); },
  };
  t.mock.method(globalThis, "fetch", async () => { calls++; return rotatedResponse(); });
  await assert.rejects(make(undefined, undefined, undefined, { store }).refresh(), AloAppAuthExpiredError);
  assert.equal(calls, 0);
});

test("real process restart: R1 -> R2, exit, cached R2 beats bootstrap R1 -> R3", () => {
  const dir = tempDir();
  const moduleUrl = new URL("./aloapp-auth-session.js", import.meta.url).href;
  const source = [
    'import assert from "node:assert/strict";',
    'import { AloAppAuthSession } from ' + JSON.stringify(moduleUrl) + ';',
    'const [dir, expected, next] = process.argv.slice(1);',
    'const session = new AloAppAuthSession("lusha", "https://api", "stale-access", "refresh1", dir);',
    'globalThis.fetch = async (_url, init) => {',
    'assert.equal(JSON.parse(init.body).refreshToken, expected);',
    'return new Response(JSON.stringify({accessToken:"access-" + next,refreshToken:next})); };',
    'await session.refresh();',
  ].join("\n");
  for (const [expected, next] of [["refresh1", "refresh2"], ["refresh2", "refresh3"]]) {
    const result = spawnSync(process.execPath, ["--input-type=module", "-e", source, dir, expected, next],
      { encoding: "utf8" });
    assert.equal(result.status, 0, result.stderr);
    assert.equal(result.stdout, "");
  }
  assert.equal(make(dir).refreshToken, "refresh3");
});

test("independent families for the same user rotate separately across adapters and instances", async (t) => {
  const dir = tempDir();
  const sessions = ["mailchimp", "gmail", "lusha"].map(name =>
    new AloAppAuthSession(name, "https://api", "same-user-access", name + "-R1", dir));
  const secondLusha = new AloAppAuthSession("lusha", "https://api", "same-user-access", "lusha-second-R1", dir,
    { sessionId: "second-lusha" });
  sessions.push(secondLusha);
  const seen = [];
  t.mock.method(globalThis, "fetch", async (_url, init) => {
    const raw = JSON.parse(init.body).refreshToken;
    seen.push(raw);
    return new Response(JSON.stringify({ accessToken: "same-user-access", refreshToken: raw + "-rotated" }));
  });
  await Promise.all(sessions.map(session => session.refresh()));
  assert.equal(new Set(seen).size, 4);
  assert.equal(new Set(sessions.map(session => session.cachePath)).size, 4);
});
