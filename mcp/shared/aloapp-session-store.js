import * as fs from "node:fs";
import { createHash, randomUUID } from "node:crypto";
import { homedir } from "node:os";
import { isAbsolute, join } from "node:path";

export function defaultStateDirectory(platform = process.platform, env = process.env, home = homedir()) {
  if (platform === "win32") {
    if (!env.LOCALAPPDATA) throw new Error("LOCALAPPDATA is required for the aloApp session store.");
    return join(env.LOCALAPPDATA, "aloapp");
  }
  if (platform === "darwin") return join(home, "Library", "Application Support", "aloapp");
  const root = env.XDG_STATE_HOME;
  return join(root && isAbsolute(root) ? root : join(home, ".local", "state"), "aloapp");
}

/** Replaceable persistence port. Implementations must durably replace state, never truncate it. */
export class SessionStore {
  load() { throw new Error("SessionStore.load must be implemented."); }
  save(_state) { throw new Error("SessionStore.save must be implemented."); }
}

/** The directory records prior ownership: a missing file in it is a lost cache, not bootstrap.
 * This is not a cross-process lock. Each configuration must have one independent refresh owner.
 */
export class FileSessionStore extends SessionStore {
  constructor({ serverName, sessionId, apiBaseUrl, cacheDir, io = fs }) {
    super();
    this.io = io;
    this.root = cacheDir ?? defaultStateDirectory();
    if (!isAbsolute(this.root)) throw new Error("Session state directory must be absolute.");
    const namespace = createHash("sha256").update(JSON.stringify([apiBaseUrl, serverName, sessionId])).digest("hex");
    this.directory = join(this.root, namespace);
    this.cachePath = join(this.directory, "session.json");
    // The unfinished cache lacks endpoint/configuration binding; do not silently reuse it.
    this.legacyPath = cacheDir || sessionId !== serverName ? null : join(homedir(), ".aloapp", `mcp-session-${serverName}.json`);
  }

  _stat(path) {
    try { return this.io.lstatSync(path); }
    catch (error) { if (error.code === "ENOENT") return null; throw error; }
  }

  _directory(path) {
    const stat = this._stat(path);
    if (!stat?.isDirectory() || stat.isSymbolicLink()) throw new Error("Unsafe session directory.");
    if (process.platform !== "win32") this.io.chmodSync(path, 0o700);
  }

  load() {
    if (this._stat(this.root)) this._directory(this.root);
    if (!this._stat(this.directory)) {
      if (this.legacyPath && this._stat(this.legacyPath)) throw new Error("Legacy session requires reauthentication.");
      return null;
    }
    this._directory(this.directory);
    const stat = this._stat(this.cachePath);
    if (!stat?.isFile() || stat.isSymbolicLink()) throw new Error("Session cache is missing or unsafe.");
    if (process.platform !== "win32") this.io.chmodSync(this.cachePath, 0o600);
    const state = JSON.parse(this.io.readFileSync(this.cachePath, "utf8"));
    if (!state || typeof state !== "object" || Array.isArray(state)) throw new Error("Invalid session state.");
    return state;
  }

  save(state) {
    this.io.mkdirSync(this.root, { recursive: true, mode: 0o700 });
    this._directory(this.root);
    this.io.mkdirSync(this.directory, { recursive: true, mode: 0o700 });
    this._directory(this.directory);
    const temporary = join(this.directory, `.session-${randomUUID()}.tmp`);
    let fd;
    try {
      fd = this.io.openSync(temporary, "wx", 0o600);
      this.io.writeFileSync(fd, JSON.stringify(state), "utf8");
      this.io.fsyncSync(fd);
      this.io.closeSync(fd);
      fd = undefined;
      this.io.renameSync(temporary, this.cachePath);
      if (process.platform !== "win32") {
        const directoryFd = this.io.openSync(this.directory, "r");
        try { this.io.fsyncSync(directoryFd); }
        finally { this.io.closeSync(directoryFd); }
      }
    } finally {
      if (fd !== undefined) this.io.closeSync(fd);
      // Only this invocation's temporary file; never remove the authoritative cache.
      try { this.io.unlinkSync(temporary); }
      catch (error) { if (error.code !== "ENOENT") throw error; }
    }
  }
}
