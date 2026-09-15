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
  add/remove product, manage billing).
- `src/App.tsx` - a plain `useState` screen switcher (`"login" | "register"` before auth, the
  Dashboard once `auth.tokens` exists) - no routing library, matching `knowledge-web-app`'s
  dependency-light style; this app only ever has these few screens.

## Local run

```bash
npm install --legacy-peer-deps   # this sandbox's npm 9.2.0 hits an arborist bug on vitest 4's
                                  # peer tree without this flag - see git history if it's fixed
npm run dev      # http://localhost:5174
npm test
npm run build
```

## Backend contract

Auth: `POST /api/v1/auth/{register,login,refresh,logout}`. Billing (all require `Authorization:
Bearer <accessToken>` except the webhook): `GET /billing/subscription` (added for this app - see
`EPCC_PLAN.md` §19/20), `POST /billing/{checkout,products,portal}`. See
`infra/platform-cdk/src/main/java/com/cead/platform/infra/PlatformStack.java` for the authoritative
route list.

## Known gap, not fixed here

`CreatePortalSessionLambdaHandler`'s javadoc already flags that `returnUrl`/`successUrl`/
`cancelUrl` are client-supplied with no origin allowlist - an open-redirect risk once real (not
just DEV-testing) traffic reaches these routes. Tracked as a release-hardening item, not addressed
in this Web V1 pass to keep scope to what was asked.

## AWS Lambda

Not applicable - static SPA (`npm run build` -> `dist/`). Not yet deployed anywhere (S3 + CloudFront
or any static host would work) - this pass only covers the app itself running locally.
