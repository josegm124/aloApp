import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { act, renderHook } from "@testing-library/react";
import { useAuth } from "./useAuth";
import * as api from "../api/ApiClient";

vi.mock("../api/ApiClient");

const FRESH_TOKENS = {
  accessToken: "access-1",
  accessTokenExpiresAt: new Date(Date.now() + 60_000).toISOString(),
  refreshToken: "refresh-1",
  refreshTokenExpiresAt: new Date(Date.now() + 86_400_000).toISOString(),
};

const EXPIRED_TOKENS = {
  ...FRESH_TOKENS,
  accessTokenExpiresAt: new Date(Date.now() - 1_000).toISOString(),
};

describe("useAuth", () => {
  beforeEach(() => {
    localStorage.clear();
    vi.clearAllMocks();
  });

  afterEach(() => {
    localStorage.clear();
  });

  it("stores tokens on login and exposes them", async () => {
    vi.mocked(api.login).mockResolvedValue(FRESH_TOKENS);
    const { result } = renderHook(() => useAuth());

    await act(async () => {
      await result.current.login("a@b.com", "pw");
    });

    expect(result.current.tokens).toEqual(FRESH_TOKENS);
    expect(JSON.parse(localStorage.getItem("aloapp.tokens")!)).toEqual(FRESH_TOKENS);
  });

  it("clears tokens on logout", async () => {
    vi.mocked(api.login).mockResolvedValue(FRESH_TOKENS);
    vi.mocked(api.logout).mockResolvedValue(undefined);
    const { result } = renderHook(() => useAuth());
    await act(async () => {
      await result.current.login("a@b.com", "pw");
    });

    await act(async () => {
      await result.current.logout();
    });

    expect(result.current.tokens).toBeNull();
    expect(localStorage.getItem("aloapp.tokens")).toBeNull();
  });

  it("refreshes an expired access token transparently", async () => {
    vi.mocked(api.login).mockResolvedValue(EXPIRED_TOKENS);
    vi.mocked(api.refresh).mockResolvedValue(FRESH_TOKENS);
    const { result } = renderHook(() => useAuth());
    await act(async () => {
      await result.current.login("a@b.com", "pw");
    });

    let token: string | null = null;
    await act(async () => {
      token = await result.current.getValidAccessToken();
    });

    expect(api.refresh).toHaveBeenCalledWith(EXPIRED_TOKENS.refreshToken);
    expect(token).toBe(FRESH_TOKENS.accessToken);
  });

  it("returns null and clears the session when refresh fails", async () => {
    vi.mocked(api.login).mockResolvedValue(EXPIRED_TOKENS);
    vi.mocked(api.refresh).mockRejectedValue(new Error("refresh token invalid"));
    const { result } = renderHook(() => useAuth());
    await act(async () => {
      await result.current.login("a@b.com", "pw");
    });

    let token: string | null = "not-null";
    await act(async () => {
      token = await result.current.getValidAccessToken();
    });

    expect(token).toBeNull();
    expect(result.current.tokens).toBeNull();
  });
});
