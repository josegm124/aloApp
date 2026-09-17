import { test, expect } from "@playwright/test";
import {
  fakeTokens,
  mockLogin,
  mockLoginRejected,
  mockLogout,
  mockRegister,
  mockChangeSubscriptionProduct,
  mockSubscriptionStatus,
  mockSubscriptionStatusNetworkFailure,
  mockCheckoutSession,
  mockPortalSession,
  mockMeetingDocuments,
  noEntitlements,
} from "./mockApi";

async function login(page: import("@playwright/test").Page, email = "e2e@example.com", password = "correct-horse") {
  await page.goto("/");
  await page.getByLabel("Email").fill(email);
  await page.getByLabel("Contraseña").fill(password);
  await page.getByRole("button", { name: "Entrar" }).click();
}

test.describe("unauthenticated state", () => {
  test("shows the login form by default, and can switch to register and back", async ({ page }) => {
    await page.goto("/");
    await expect(page.getByRole("heading", { name: "Iniciar sesión" })).toBeVisible();

    await page.getByRole("button", { name: "Crear una" }).click();
    await expect(page.getByRole("heading", { name: "Crear cuenta" })).toBeVisible();

    await page.getByRole("button", { name: "Iniciar sesión" }).click();
    await expect(page.getByRole("heading", { name: "Iniciar sesión" })).toBeVisible();
  });

  test("rejected login shows a mapped error and stays on the login form", async ({ page }) => {
    await mockLoginRejected(page);
    await login(page, "e2e@example.com", "wrong-password");
    await expect(page.getByText("Email o contraseña incorrectos.")).toBeVisible();
    await expect(page.getByRole("heading", { name: "Iniciar sesión" })).toBeVisible();
  });

  test("registering creates the account and auto-logs in straight to the dashboard", async ({ page }) => {
    await mockRegister(page);
    await mockLogin(page);
    await mockSubscriptionStatus(page, { status: "NONE", products: [], currentPeriodEnd: null, entitlements: noEntitlements() });

    await page.goto("/");
    await page.getByRole("button", { name: "Crear una" }).click();
    await page.getByLabel("Nombre").fill("E2E Tester");
    await page.getByLabel("Email").fill("e2e@example.com");
    await page.getByLabel("Contraseña").fill("correct-horse-battery");
    await page.getByRole("button", { name: "Crear cuenta" }).click();

    await expect(page.getByRole("button", { name: "Cerrar sesión" })).toBeVisible();
  });
});

test.describe("dashboard render", () => {
  test("renders plan status and entitlements after login", async ({ page }) => {
    await mockLogin(page);
    await mockSubscriptionStatus(page, {
      status: "ACTIVE",
      products: ["MAILCHIMP", "MEETING"],
      currentPeriodEnd: "2026-10-01T00:00:00Z",
      entitlements: { ...noEntitlements(), MAILCHIMP: "ACTIVE", MEETING: "ACTIVE" },
    });
    await mockMeetingDocuments(page, []);

    await login(page);

    await expect(page.getByRole("heading", { name: "AloCode" })).toBeVisible();
    await expect(page.getByRole("button", { name: "Cerrar sesión" })).toBeVisible();
    await expect(page.getByText("Activa", { exact: true })).toBeVisible();

    const entitlementList = page.locator(".entitlement-list");
    await expect(entitlementList.locator("li", { hasText: "Mailchimp" }).getByText("Activo")).toBeVisible();
    await expect(entitlementList.locator("li", { hasText: "Lusha" }).getByText("Inactivo")).toBeVisible();
  });
});

test.describe("entitlement-driven tools", () => {
  test("MeetingDocuments renders when MEETING is ACTIVE", async ({ page }) => {
    await mockLogin(page);
    await mockSubscriptionStatus(page, {
      status: "ACTIVE",
      products: ["MEETING"],
      currentPeriodEnd: null,
      entitlements: { ...noEntitlements(), MEETING: "ACTIVE" },
    });
    await mockMeetingDocuments(page, [
      {
        documentId: "doc-1",
        filename: "notes.txt",
        status: "READY",
        chunkCount: 3,
        failureReason: null,
        createdAt: "2026-09-01T00:00:00Z",
        updatedAt: "2026-09-01T00:00:00Z",
      },
    ]);

    await login(page);

    await expect(page.getByRole("heading", { name: "Meeting Knowledge Assistant" })).toBeVisible();
    await expect(page.getByText("notes.txt")).toBeVisible();
    await expect(page.getByText("Listo")).toBeVisible();
  });

  test("MeetingDocuments is absent when MEETING is not entitled", async ({ page }) => {
    await mockLogin(page);
    await mockSubscriptionStatus(page, {
      status: "ACTIVE",
      products: ["MAILCHIMP"],
      currentPeriodEnd: null,
      entitlements: { ...noEntitlements(), MAILCHIMP: "ACTIVE" },
    });

    await login(page);

    await expect(page.getByRole("heading", { name: "AloCode" })).toBeVisible();
    await expect(page.getByRole("heading", { name: "Meeting Knowledge Assistant" })).toHaveCount(0);
  });
});

test.describe("billing actions", () => {
  test("subscribing to a product initiates Stripe Checkout via a real redirect", async ({ page, baseURL }) => {
    await mockLogin(page);
    await mockSubscriptionStatus(page, {
      status: "NONE",
      products: [],
      currentPeriodEnd: null,
      entitlements: noEntitlements(),
    });
    const checkoutUrl = `${baseURL}/mock-checkout-landing?session=test123`;
    await mockCheckoutSession(page, checkoutUrl);

    await login(page);

    await page.locator("li", { hasText: "Mailchimp" }).getByRole("button", { name: "Suscribirse" }).click();
    await page.waitForURL("**/mock-checkout-landing*");
    expect(page.url()).toBe(checkoutUrl);
  });

  test("managing billing initiates the Stripe portal via a real redirect", async ({ page, baseURL }) => {
    await mockLogin(page);
    await mockSubscriptionStatus(page, {
      status: "ACTIVE",
      products: ["GMAIL"],
      currentPeriodEnd: "2026-10-01T00:00:00Z",
      entitlements: { ...noEntitlements(), GMAIL: "ACTIVE" },
    });
    const portalUrl = `${baseURL}/mock-portal-landing`;
    await mockPortalSession(page, portalUrl);

    await login(page);

    await page.getByRole("button", { name: "Gestionar facturación" }).click();
    await page.waitForURL("**/mock-portal-landing*");
    expect(page.url()).toBe(portalUrl);
  });

  test("adding and removing a product on an existing subscription calls the products endpoint correctly", async ({ page }) => {
    await mockLogin(page);
    await mockSubscriptionStatus(page, {
      status: "ACTIVE",
      products: ["GMAIL"],
      currentPeriodEnd: "2026-10-01T00:00:00Z",
      entitlements: { ...noEntitlements(), GMAIL: "ACTIVE" },
    });
    const seenRequests = await mockChangeSubscriptionProduct(page);

    await login(page);
    await expect(page.getByRole("heading", { name: "AloCode" })).toBeVisible();

    // The mocked GET /billing/subscription is static, so the entitlement list itself won't visibly
    // change after either action - what this test locks in is that each button click hits
    // /billing/products with exactly the right product/action payload and the UI doesn't error out.
    await page.locator("li", { hasText: "Mailchimp" }).getByRole("button", { name: "Agregar" }).click();
    await expect.poll(() => seenRequests.length).toBe(1);
    await expect(page.locator(".form-error")).toHaveCount(0);

    await page.locator("li", { hasText: "Gmail" }).getByRole("button", { name: "Quitar" }).click();
    await expect.poll(() => seenRequests.length).toBe(2);
    await expect(page.locator(".form-error")).toHaveCount(0);

    expect(seenRequests).toEqual([
      { product: "mailchimp", action: "add" },
      { product: "gmail", action: "remove" },
    ]);
  });
});

test.describe("logout", () => {
  test("clears the session and returns to the login form", async ({ page }) => {
    await mockLogin(page);
    await mockSubscriptionStatus(page, {
      status: "ACTIVE",
      products: ["MAILCHIMP"],
      entitlements: { ...noEntitlements(), MAILCHIMP: "ACTIVE" },
      currentPeriodEnd: null,
    });
    await mockLogout(page);

    await login(page);
    await expect(page.getByRole("button", { name: "Cerrar sesión" })).toBeVisible();

    await page.getByRole("button", { name: "Cerrar sesión" }).click();

    await expect(page.getByRole("heading", { name: "Iniciar sesión" })).toBeVisible();
    const storedTokens = await page.evaluate(() => localStorage.getItem("aloapp.tokens"));
    expect(storedTokens).toBeNull();
  });
});

test.describe("backend error state", () => {
  test("a network failure loading subscription status shows a connection error, not a crash", async ({ page }) => {
    await mockLogin(page);
    await mockSubscriptionStatusNetworkFailure(page);

    await login(page);

    await expect(page.getByText("No se pudo conectar con el servidor.")).toBeVisible();
    await expect(page.getByRole("heading", { name: "AloCode" })).toBeVisible();
  });

  test("session pre-seeded with an already-expired token and a failing refresh returns to login instead of hanging or crashing", async ({
    page,
  }) => {
    // Simulates the "stale/corrupt session" case: a stored token pair whose access token is
    // already expired and whose refresh the backend now rejects (revoked/expired refresh token).
    // useAuth.getValidAccessToken() clears the session as soon as that refresh fails, so App swaps
    // straight back to the login screen - it never gets far enough to render Dashboard's own error
    // banner, which is the behavior this test locks in (no stuck spinner, no uncaught rejection).
    const expiredTokens = fakeTokens({ accessTokenExpiresAt: new Date(0).toISOString() });
    await page.addInitScript((tokens) => {
      window.localStorage.setItem("aloapp.tokens", JSON.stringify(tokens));
    }, expiredTokens);
    await page.route("**/api/v1/auth/refresh", (route) =>
      route.fulfill({ status: 401, contentType: "application/json", body: JSON.stringify({ code: "INVALID_REFRESH_TOKEN", message: "expired" }) })
    );

    await page.goto("/");

    await expect(page.getByRole("heading", { name: "Iniciar sesión" })).toBeVisible();
    const storedTokens = await page.evaluate(() => localStorage.getItem("aloapp.tokens"));
    expect(storedTokens).toBeNull();
  });
});
