import { defineConfig, devices } from "@playwright/test";

// Release hardening: minimal real-browser E2E coverage (login, dashboard render,
// entitlement-driven tools, checkout/portal initiation, logout, backend error state).
// The backend API is intercepted via page.route() in every test (see e2e/mockApi.ts) rather than
// hitting the live AWS DEV stack - that boundary (auth/billing/entitlement logic) is already
// covered by real curl-based E2E elsewhere in this project; what these tests verify is that the
// ACTUAL rendered app - real React code, real browser DOM, real click/navigation behavior -
// reacts correctly to whatever the backend says, deterministically and without live-network
// flakiness in an automated run.
export default defineConfig({
  testDir: "./e2e",
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 1 : 0,
  reporter: [["list"]],
  use: {
    baseURL: "http://localhost:5175",
    trace: "retain-on-failure",
    launchOptions: {
      // Sandboxed CI-style environments frequently can't set up Chrome's own sandbox namespaces.
      args: ["--no-sandbox"],
    },
  },
  projects: [{ name: "chromium", use: { ...devices["Desktop Chrome"] } }],
  webServer: {
    command: "npm run dev -- --port 5175 --strictPort",
    url: "http://localhost:5175",
    reuseExistingServer: !process.env.CI,
    timeout: 30_000,
  },
});
