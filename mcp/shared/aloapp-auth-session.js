import { FileSessionStore } from "./aloapp-session-store.js";

export class AloAppAuthExpiredError extends Error {
  constructor() {
    super("SESSION_REAUTHENTICATION_REQUIRED: Sign in again to obtain an independent aloApp session family, then configure a new ALOAPP_SESSION_ID and bootstrap credentials. Never reuse the old bootstrap token.");
    this.name = "AloAppAuthExpiredError";
    this.code = "SESSION_REAUTHENTICATION_REQUIRED";
    this.body = { success: false, error: { code: this.code, message: this.message } };
  }
}

export function normalizeApiBaseUrl(value) {
  let url;
  try { url = new URL(value); } catch { throw new Error("ALOAPP_API_BASE_URL must be an HTTPS aloApp endpoint."); }
  if (url.protocol !== "https:" || url.username || url.password || url.search || url.hash ||
      url.hostname === "localhost" || url.hostname.endsWith(".localhost") ||
      url.hostname === "[::1]" || /^127\./.test(url.hostname)) {
    throw new Error("ALOAPP_API_BASE_URL must be an HTTPS remote endpoint without credentials, query or fragment.");
  }
  return url.href.replace(/\/+$/, "");
}

const token = value => typeof value === "string" && value.length > 0 && !/\s/.test(value);

/** One configuration owns one independent F001 family. No cross-process token sharing. */
export class AloAppAuthSession {
  constructor(serverName, apiBaseUrl, initialAccessToken, initialRefreshToken, cacheDir,
    { sessionId = serverName, store, refreshTimeoutMs = 30_000 } = {}) {
    if (!/^[a-zA-Z0-9_-]+$/.test(serverName ?? "") || !/^[a-zA-Z0-9_-]{1,128}$/.test(sessionId ?? "")) {
      throw new Error("ALOAPP_SESSION_ID must contain 1-128 letters, digits, underscores or hyphens.");
    }
    this.apiBaseUrl = normalizeApiBaseUrl(apiBaseUrl);
    this.store = store ?? new FileSessionStore({ serverName, sessionId, apiBaseUrl: this.apiBaseUrl, cacheDir });
    this.cachePath = this.store.cachePath;
    this.refreshTimeoutMs = refreshTimeoutMs;
    this.inFlightRefresh = null;
    this.invalid = false;
    this.generation = 0;
    try {
      const cached = this.store.load();
      if (cached !== null) {
        if (cached.version !== 1 || cached.status !== "active" || !token(cached.refreshToken) ||
            (cached.accessToken !== undefined && !token(cached.accessToken))) throw new Error("Invalid cache.");
        this.accessToken = cached.accessToken;
        this.refreshToken = cached.refreshToken;
      } else {
        if (!token(initialRefreshToken) || (initialAccessToken !== undefined && !token(initialAccessToken))) {
          throw new Error("Bootstrap credentials required.");
        }
        this.accessToken = initialAccessToken;
        this.refreshToken = initialRefreshToken;
        this._persist();
      }
    } catch {
      this.invalid = true;
      throw new AloAppAuthExpiredError();
    }
  }

  _persist() {
    this.store.save({ version: 1, status: "active", accessToken: this.accessToken, refreshToken: this.refreshToken });
  }

  getAccessToken() {
    if (this.invalid) throw new AloAppAuthExpiredError();
    return this.accessToken;
  }

  invalidate() {
    this.invalid = true;
    this.accessToken = undefined;
    this.refreshToken = undefined;
    try { this.store.save({ version: 1, status: "reauthentication_required" }); }
    catch { /* An already durable 'refreshing' marker still blocks replay after a failed write. */ }
  }

  // generation handles late 401s arriving AFTER a concurrent refresh has already completed.
  async refresh(failedGeneration = this.generation) {
    if (this.invalid) throw new AloAppAuthExpiredError();
    if (this.inFlightRefresh) return this.inFlightRefresh;
    if (failedGeneration !== this.generation) return this.getAccessToken();
    this.inFlightRefresh = this._rotate();
    try { return await this.inFlightRefresh; }
    finally { this.inFlightRefresh = null; }
  }

  async _rotate() {
    try {
      // Persist BEFORE sending a single-use token. A crash, ambiguous transport failure or a
      // lost response requires reauthentication, never replay of a possibly consumed token.
      this.store.save({ version: 1, status: "refreshing" });
      const res = await fetch(this.apiBaseUrl + "/api/v1/auth/refresh", {
        method: "POST",
        redirect: "error",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ refreshToken: this.refreshToken }),
        signal: AbortSignal.timeout(this.refreshTimeoutMs),
      });
      if (!res.ok) throw new Error("Refresh rejected.");
      const body = await res.json();
      if (!token(body?.accessToken) || !token(body?.refreshToken) || body.refreshToken === this.refreshToken) {
        throw new Error("Invalid refresh response.");
      }
      // Validate F001 expiration metadata when supplied. Identity/JWT verification stays
      // at the authorizer; the client never treats a decoded JWT as authenticated identity.
      for (const field of ["accessTokenExpiresAt", "refreshTokenExpiresAt"]) {
        if (body[field] !== undefined && (typeof body[field] !== "string" ||
            !Number.isFinite(Date.parse(body[field])) || Date.parse(body[field]) <= Date.now())) {
          throw new Error("Invalid token expiration.");
        }
      }
      this.accessToken = body.accessToken;
      this.refreshToken = body.refreshToken;
      this._persist();
      this.generation++;
      return this.accessToken;
    } catch {
      this.invalidate();
      throw new AloAppAuthExpiredError();
    }
  }
}
