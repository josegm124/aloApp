import { AloAppAuthSession, AloAppAuthExpiredError } from "./aloapp-auth-session.js";
export { AloAppAuthExpiredError };

/** All SaaS adapters use this client. A request retries only once after an authorizer 401. */
export function createAloAppApiClient({
  serverName, apiBaseUrl, accessToken, refreshToken, cacheDir, sessionId = serverName, store, refreshTimeoutMs,
}) {
  const session = new AloAppAuthSession(serverName, apiBaseUrl, accessToken, refreshToken, cacheDir,
    { sessionId, store, refreshTimeoutMs });

  // Never expose raw transport errors or reflected auth values through an MCP response.
  const secrets = new Set([accessToken, refreshToken].filter(Boolean));
  function rememberTokens() {
    if (session.accessToken) secrets.add(session.accessToken);
    if (session.refreshToken) secrets.add(session.refreshToken);
  }
  function sanitize(value) {
    if (typeof value === "string") {
      for (const secret of secrets) value = value.split(secret).join("[REDACTED]");
      return value;
    }
    if (Array.isArray(value)) return value.map(sanitize);
    if (value && typeof value === "object") {
      return Object.fromEntries(Object.entries(value).map(([key, item]) =>
        [sanitize(key), /^(access_?token|refresh_?token|authorization)$/i.test(key) ? "[REDACTED]" : sanitize(item)]));
    }
    return value;
  }

  async function doFetch(method, path, body, timeoutMs) {
    rememberTokens();
    const headers = { Authorization: "Bearer " + session.getAccessToken() };
    if (body !== undefined) headers["Content-Type"] = "application/json";
    try {
      const res = await fetch(session.apiBaseUrl + path, {
        method, headers, redirect: "error",
        body: body !== undefined ? JSON.stringify(body) : undefined,
        signal: AbortSignal.timeout(timeoutMs),
      });
      const text = await res.text();
      let data;
      try { data = text ? JSON.parse(text) : null; } catch { data = text; }
      return { status: res.status, ok: res.ok, data: sanitize(data) };
    } catch {
      throw new Error("ALOAPP_API_REQUEST_FAILED: The aloApp API request could not be completed.");
    }
  }

  return {
    _session: session, // Test seam; never included in a tool result.
    async call(method, path, body, timeoutMs = 30_000) {
      // Paths are adapter-owned, never absolute URLs, auth endpoints or traversal. "meeting" added
      // for knowledge-mcp's SaaS mode - bare /meeting/... only (Meeting has no local desktop mode,
      // so unlike lusha/gmail/mailchimp it never needs the legacy api/v1/ form).
      if (typeof path !== "string" || !/^\/(?:lusha|gmail|mailchimp|meeting|integrations|api\/v1\/(?:lusha|gmail|mailchimp|system))(?:\/|$)/.test(path) ||
          path.includes("\\") || /(?:^|\/)\.\.?(?:\/|$)/.test(path) || /%2e|%2f|%5c/i.test(path.split("?")[0])) {
        throw new Error("Invalid aloApp product API path.");
      }
      let generation = session.generation;
      let refreshed = false;
      if (!session.getAccessToken()) {
        await session.refresh(generation);
        refreshed = true;
        generation = session.generation;
      }
      let res = await doFetch(method, path, body, timeoutMs);
      if (res.status === 401 && !refreshed) {
        await session.refresh(generation);
        res = await doFetch(method, path, body, timeoutMs);
      }
      if (!res.ok) {
        const err = new Error("HTTP " + res.status + " from aloApp");
        err.status = res.status;
        err.body = res.data;
        throw err;
      }
      return res.data;
    },
  };
}
