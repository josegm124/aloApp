import type { Page } from "@playwright/test";
import type { SubscriptionStatusResponse, MeetingDocument, TokenPair } from "../src/types";

// Route globs match the request path regardless of which origin ApiClient's API_BASE_URL resolves
// to (the live deployed AWS URL by default, or a VITE_API_BASE_URL override) - Playwright
// intercepts before the request leaves the browser, so none of these tests ever reach AWS.

export function fakeTokens(overrides: Partial<TokenPair> = {}): TokenPair {
  const now = Date.now();
  return {
    accessToken: "fake-access-token",
    accessTokenExpiresAt: new Date(now + 15 * 60_000).toISOString(),
    refreshToken: "fake-refresh-token",
    refreshTokenExpiresAt: new Date(now + 7 * 24 * 60 * 60_000).toISOString(),
    ...overrides,
  };
}

export async function mockLogin(page: Page, tokens: TokenPair = fakeTokens()) {
  await page.route("**/api/v1/auth/login", (route) =>
    route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify(tokens) })
  );
}

export async function mockLoginRejected(page: Page, status = 401, code = "INVALID_CREDENTIALS", message = "Invalid credentials") {
  await page.route("**/api/v1/auth/login", (route) =>
    route.fulfill({ status, contentType: "application/json", body: JSON.stringify({ code, message }) })
  );
}

export async function mockLogout(page: Page) {
  await page.route("**/api/v1/auth/logout", (route) => route.fulfill({ status: 204, body: "" }));
}

export async function mockRegister(page: Page, id = "user-e2e", email = "e2e@example.com") {
  await page.route("**/api/v1/auth/register", (route) =>
    route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify({ id, email }) })
  );
}

/** Returns the request bodies seen, so a test can assert the exact product/action sent. */
export async function mockChangeSubscriptionProduct(page: Page): Promise<Array<{ product: string; action: string }>> {
  const seen: Array<{ product: string; action: string }> = [];
  await page.route("**/billing/products", async (route) => {
    seen.push(route.request().postDataJSON());
    await route.fulfill({ status: 204, body: "" });
  });
  return seen;
}

export async function mockSubscriptionStatus(page: Page, status: SubscriptionStatusResponse) {
  await page.route("**/billing/subscription", (route) =>
    route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify(status) })
  );
}

export async function mockSubscriptionStatusNetworkFailure(page: Page) {
  await page.route("**/billing/subscription", (route) => route.abort("failed"));
}

export async function mockCheckoutSession(page: Page, checkoutUrl: string) {
  await page.route("**/billing/checkout", (route) =>
    route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify({ checkoutUrl }) })
  );
}

export async function mockPortalSession(page: Page, portalUrl: string) {
  await page.route("**/billing/portal", (route) =>
    route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify({ portalUrl }) })
  );
}

export async function mockMeetingDocuments(page: Page, documents: MeetingDocument[]) {
  await page.route("**/meeting/documents", (route) =>
    route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({ success: true, data: documents, executionId: "exec_test" }),
    })
  );
}

export function noEntitlements(): SubscriptionStatusResponse["entitlements"] {
  return { MAILCHIMP: "INACTIVE", LUSHA: "INACTIVE", GMAIL: "INACTIVE", MEETING: "INACTIVE" };
}
