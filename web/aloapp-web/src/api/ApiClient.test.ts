import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError, login } from "./ApiClient";

describe("ApiClient", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("returns the parsed body on a successful response", async () => {
    const tokens = { accessToken: "a", accessTokenExpiresAt: "x", refreshToken: "r", refreshTokenExpiresAt: "y" };
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(new Response(JSON.stringify(tokens), { status: 200 }))
    );

    const result = await login("a@b.com", "pw");

    expect(result).toEqual(tokens);
  });

  it("throws an ApiError with the backend's code and message on a non-2xx response", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(
        new Response(JSON.stringify({ code: "INVALID_CREDENTIALS", message: "bad password" }), { status: 401 })
      )
    );

    await expect(login("a@b.com", "wrong")).rejects.toMatchObject({
      status: 401,
      code: "INVALID_CREDENTIALS",
    });
  });

  it("throws an ApiError with status 0 when the network request itself fails", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockRejectedValue(new TypeError("Failed to fetch"))
    );

    const err = await login("a@b.com", "pw").catch((e) => e);

    expect(err).toBeInstanceOf(ApiError);
    expect((err as ApiError).status).toBe(0);
  });
});
