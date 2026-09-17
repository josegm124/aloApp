# aloapp-web

React + TypeScript + Vite frontend for Web V1 - **minimal scope only**: register/login, view
current plan/entitlements, subscribe/change products (Stripe Checkout), manage billing (Stripe
Customer Portal). No functional per-product UI yet (Mailchimp/Lusha/Gmail/Meeting stay MCP-only) -
see `EPCC_PLAN.md` for the scope decision.

Same stack/conventions as `web/knowledge-web-app` (plain React 18 + Vite + TypeScript + Vitest, no
router library, no CSS framework, no state-management library) as a separate, standalone app -
`knowledge-web-app` is untouched.

- `src/api/ApiClient.ts` - typed `fetch` wrapper (`ApiError` with `status`/`code`/`message`).
  Defaults to the live deployed AWS API (`VITE_API_BASE_URL`), since no local dev server
  implements the billing routes (they only exist as deployed Lambdas).
- `src/auth/useAuth.ts` - JWT session management: `localStorage` persistence, login/register/
  logout, and `getValidAccessToken()` which transparently refreshes an expired access token.
- `src/components/` - `LoginForm`, `RegisterForm`, `Dashboard` (plan/entitlements, subscribe,
  add/remove product, manage billing), `MeetingDocuments` (upload/list/status/delete only - shown
  conditionally when the `MEETING` entitlement is `ACTIVE`; the Q&A conversation itself stays
  MCP-only, no chat UI here by design).
- `src/App.tsx` - a plain `useState` screen switcher (`"login" | "register"` before auth, the
  Dashboard once `auth.tokens` exists) - no routing library, matching `knowledge-web-app`'s
  dependency-light style; this app only ever has these few screens.

## Local run

```bash
npm install --legacy-peer-deps   # this sandbox's npm 9.2.0 hits an arborist bug on vitest 4's
                                  # peer tree without this flag - see git history if it's fixed
npm run dev      # http://localhost:5174
npm test         # vitest, unit tests
npm run build
npm run e2e      # Playwright - real rendered browser, backend mocked via page.route() interception,
                 # not a live-stack E2E. First run: npx playwright install chromium.
```

## Backend contract

Auth: `POST /api/v1/auth/{register,login,refresh,logout}`. Billing (all require `Authorization:
Bearer <accessToken>` except the webhook): `GET /billing/subscription` (added for this app - see
`EPCC_PLAN.md` §19/20), `POST /billing/{checkout,products,portal}`. See
`infra/platform-cdk/src/main/java/com/cead/platform/infra/PlatformStack.java` for the authoritative
route list.

## Redirect-origin allowlisting

**Fixed (Release Hardening §2)** - was previously an open note here about `returnUrl`/
`successUrl`/`cancelUrl` having no origin allowlist. `AllowedRedirectOrigins`
(`common-platform`) now validates every one of these against `WEB_APP_ALLOWED_ORIGINS` (exact
`scheme://host[:port]` match via `java.net.URI`, fails closed) before `CreateCheckoutSessionFunction`
/`CreatePortalSessionFunction` ever mint a Stripe URL - see that class's own tests for the full
bypass-attempt coverage.

## Deployment

**Deployed (Release Hardening §3.3)** - static SPA (`npm run build` -> `dist/`), hosted on a
private S3 bucket readable only by CloudFront via Origin Access Control (never a public bucket
policy), HTTPS-only, with both 403 and 404 mapped back to `index.html`/200 for SPA client-side
routing. Defined in `infra/platform-cdk`'s `PlatformStack.webAppHosting()`, deployed as part of the
same `AloAppPlatformStack` the backend Lambdas live in - live URL is that stack's `WebAppUrl`
output (`aws cloudformation describe-stacks --stack-name AloAppPlatformStack --query
"Stacks[0].Outputs"`, profile `aloapp-dev`, region `us-east-1`) rather than hardcoded here, since a
bucket/distribution replacement would change it.
