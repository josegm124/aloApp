import { useCallback, useState } from "react";
import * as api from "../api/ApiClient";
import type { TokenPair } from "../types";

const STORAGE_KEY = "aloapp.tokens";

function loadStoredTokens(): TokenPair | null {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    return raw ? (JSON.parse(raw) as TokenPair) : null;
  } catch {
    // Private browsing / blocked storage - treat as logged out rather than crash the app.
    return null;
  }
}

function storeTokens(tokens: TokenPair | null) {
  try {
    if (tokens) localStorage.setItem(STORAGE_KEY, JSON.stringify(tokens));
    else localStorage.removeItem(STORAGE_KEY);
  } catch {
    // Same as above - a failed write just means the session won't survive a reload.
  }
}

export interface Auth {
  tokens: TokenPair | null;
  register: (email: string, password: string, displayName: string) => Promise<void>;
  login: (email: string, password: string) => Promise<void>;
  logout: () => Promise<void>;
  /** Refreshes first if the access token has already expired; returns null if there's no session at all. */
  getValidAccessToken: () => Promise<string | null>;
}

export function useAuth(): Auth {
  const [tokens, setTokens] = useState<TokenPair | null>(loadStoredTokens);

  const login = useCallback(async (email: string, password: string) => {
    const pair = await api.login(email, password);
    setTokens(pair);
    storeTokens(pair);
  }, []);

  const register = useCallback(
    async (email: string, password: string, displayName: string) => {
      await api.register(email, password, displayName);
      await login(email, password);
    },
    [login]
  );

  const logout = useCallback(async () => {
    if (tokens) {
      try {
        await api.logout(tokens.refreshToken);
      } catch {
        // Best-effort server-side revocation - clear the local session regardless.
      }
    }
    setTokens(null);
    storeTokens(null);
  }, [tokens]);

  const getValidAccessToken = useCallback(async () => {
    if (!tokens) return null;
    if (new Date(tokens.accessTokenExpiresAt).getTime() > Date.now() + 5_000) {
      return tokens.accessToken;
    }
    try {
      const refreshed = await api.refresh(tokens.refreshToken);
      setTokens(refreshed);
      storeTokens(refreshed);
      return refreshed.accessToken;
    } catch {
      // Refresh token expired/revoked - the session is over, force a fresh login.
      setTokens(null);
      storeTokens(null);
      return null;
    }
  }, [tokens]);

  return { tokens, register, login, logout, getValidAccessToken };
}
