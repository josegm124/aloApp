import { test } from "node:test";
import assert from "node:assert/strict";
import * as fs from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { FileSessionStore, defaultStateDirectory } from "./aloapp-session-store.js";

const tempDir = () => fs.mkdtempSync(join(tmpdir(), "aloapp-store-test-"));
const make = (cacheDir, overrides = {}) => new FileSessionStore({
  serverName: "lusha", sessionId: "claude-lusha-main", apiBaseUrl: "https://api/prod", cacheDir, ...overrides,
});

test("default directories follow OS conventions, never cwd or a relative XDG path", () => {
  assert.equal(defaultStateDirectory("linux", {}, "/test-home"), "/test-home/.local/state/aloapp");
  assert.equal(defaultStateDirectory("linux", { XDG_STATE_HOME: "relative" }, "/test-home"), "/test-home/.local/state/aloapp");
  assert.equal(defaultStateDirectory("linux", { XDG_STATE_HOME: "/state" }, "/test-home"), "/state/aloapp");
  assert.equal(defaultStateDirectory("darwin", {}, "/test-home"), "/test-home/Library/Application Support/aloapp");
  assert.equal(defaultStateDirectory("win32", { LOCALAPPDATA: "/appdata" }), join("/appdata", "aloapp"));
});

test("namespace includes adapter, configuration and endpoint, with no raw identity in filename", () => {
  const root = tempDir();
  const stores = [make(root), make(root, { sessionId: "another-lusha" }),
    make(root, { serverName: "gmail" }), make(root, { apiBaseUrl: "https://api/dev" })];
  assert.equal(new Set(stores.map(store => store.cachePath)).size, 4);
  assert.ok(!stores[0].cachePath.includes("claude-lusha-main"));
  stores[0].save({ marker: "first-environment" });
  for (const store of stores.slice(1)) assert.equal(store.load(), null);
});

test("replacement writes to an exclusive temporary file, fsyncs and closes it before rename", () => {
  const events = [];
  const io = { ...fs };
  for (const method of ["openSync", "writeFileSync", "fsyncSync", "closeSync", "renameSync"]) {
    io[method] = (...args) => { events.push([method, ...args]); return fs[method](...args); };
  }
  const store = make(tempDir(), { io });
  store.save({ marker: "old" });
  events.length = 0;
  store.save({ marker: "new" });
  assert.deepEqual(events.slice(0, 5).map(event => event[0]),
    ["openSync", "writeFileSync", "fsyncSync", "closeSync", "renameSync"]);
  assert.equal(events[0][2], "wx");
  assert.equal(events[0][3], 0o600);
  assert.notEqual(events[0][1], store.cachePath);
  assert.equal(events[4][2], store.cachePath);
  assert.deepEqual(store.load(), { marker: "new" });
  assert.deepEqual(fs.readdirSync(store.directory), ["session.json"]);
});

test("failed replacement preserves the original cache and removes only its own temporary", () => {
  const root = tempDir();
  const store = make(root);
  store.save({ marker: "old" });
  const broken = make(root, { io: { ...fs, renameSync() { throw new Error("disk failure"); } } });
  assert.throws(() => broken.save({ marker: "new" }), /disk failure/);
  assert.deepEqual(store.load(), { marker: "old" });
  assert.deepEqual(fs.readdirSync(store.directory), ["session.json"]);
});

test("existing Unix directory and file permissions are tightened when loaded", { skip: process.platform === "win32" }, () => {
  const store = make(tempDir());
  store.save({ marker: "cached" });
  fs.chmodSync(store.root, 0o755);
  fs.chmodSync(store.directory, 0o755);
  fs.chmodSync(store.cachePath, 0o644);
  store.load();
  assert.equal(fs.statSync(store.root).mode & 0o777, 0o700);
  assert.equal(fs.statSync(store.directory).mode & 0o777, 0o700);
  assert.equal(fs.statSync(store.cachePath).mode & 0o777, 0o600);
});

test("symlinked session files are rejected", { skip: process.platform === "win32" }, () => {
  const store = make(tempDir());
  store.save({ marker: "cached" });
  const target = join(store.directory, "other.json");
  fs.renameSync(store.cachePath, target);
  fs.symlinkSync(target, store.cachePath);
  assert.throws(() => store.load(), /unsafe/);
});
