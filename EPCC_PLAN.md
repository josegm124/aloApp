# Plan: aloApp SaaS V1 — Code-Grounded Refinement (v3)

**Created**: 2026-09-12 | **Revised**: 2026-09-12 (v3 — all F001/F002 architecture decisions closed)
**Source doc**: `~/Downloads/aloApp_SaaS_V1_Codex_Plan.md` | **Complexity**: Complex
**Status**: **F001 implemented** (see `epcc-progress.md` Session 5). **F002, F003, F004 remain
unimplemented** — every task description for them below (DynamoDB repos, Lambda Authorizer,
entitlement/usage checks, Mailchimp Lambda, Gmail rebuild, etc.) is still a plan, not a status
report. Nothing in this document should be read as "already built" unless it is explicitly F001.
All fifteen architecture decisions (D1-D7 from v2, plus the five closed in §8) remain **FINAL for
V1** unless real code or AWS constraints prove one technically impossible.

> **Correction (2026-09-12)**: an earlier conversational summary of this plan's gap analysis
> described F003's `EntitlementRepository`/usage work in past tense ("built", "construyó"), which
> could be misread as already-implemented. It was not, and is not now — F003 has not been started.
> This correction changes wording only; it does not change any architecture decision.

> This revision supersedes v1's F001/F002/F003 numbering and task content. §1-3 (objective,
> current-state analysis, corrections) are unchanged from v1 and not repeated in full — see the
> prior version in git history if needed. This document is now the complete, current plan.

## 1. Objective (unchanged)

Ground the SaaS V1 architecture in the real repo, keep Phase 1+ deterministic before code starts.
v1 covered the initial Auth/Mailchimp/Gmail split; v2 locks the JWT/refresh-token design, the API
Gateway authorization boundary, repository-implementation pattern, `common-platform`'s scope, the
production filesystem rule, and production MCP behavior — all per your confirmed decisions below —
and re-sequences near-term work so Mailchimp's first AWS slice is a true reference pattern instead
of a shortcut.

## 2. Confirmed Architecture Decisions (this revision)

**D1 — JWT + refresh token strategy**:
- Access JWT: **15-minute TTL** (chosen from your 15-30 min range), claims limited to `sub`
  (canonical `userId`), `iat`, `exp`. No provider credentials, no entitlement/subscription state,
  no sensitive user data.
- Refresh token: opaque, cryptographically random (not a JWT). Server stores only a hash of it,
  never the raw value. **30-day absolute expiry**, rotated on every successful refresh (old token
  invalidated immediately), reuse detection on an already-rotated token, logout/revocation
  invalidates the corresponding refresh session/token family.
- **Final (locked)**: 15-minute access TTL and 30-day refresh expiry are fixed values, used
  consistently across implementation, configuration, documentation, and tests. Not to be
  revisited absent a concrete technical blocker.

**D2 — Authentication at the API Gateway boundary**: an AWS Lambda Authorizer (reusing
`common-platform`'s access-token validation logic) sits in front of every product Lambda.
`/api/v1/auth/{register,login,refresh,logout}` are the **only** routes that skip the Authorizer at
the API Gateway boundary. **"Public" here means "does not require an access JWT at the gateway" —
it does not mean unauthenticated**: `POST /refresh` must validate the supplied refresh token
against server-side persisted state (hash lookup, expiry, family/rotation status); `POST /logout`
must likewise validate the supplied refresh token/session before revoking it, and must work even
when the caller's access JWT has already expired. Every other route (Mailchimp, Lusha, Gmail,
Meeting, and all future product/business endpoints) requires the Authorizer, with no exceptions
added silently — a future endpoint with a genuinely different security model (e.g. a Stripe webhook
authenticated by Stripe's own signature rather than a user JWT) is only added as an explicitly
documented exception when that endpoint actually exists, not assumed now. Product Lambdas receive
an already-authenticated principal exposing at minimum `userId` and do not re-parse or re-verify
JWTs — entitlement/subscription state is never placed in that context; entitlement and quota
checks stay downstream application responsibilities (F003).

**D2a — Lambda Authorizer caching**: **final — disabled for V1 (cache TTL = 0)**. Every request
re-invokes the Authorizer; no authorization decision is ever served from a stale cache. The
Authorizer's only job is identity (`userId`); it never resolves or caches entitlement/subscription
state. Revisit only if production request-volume metrics justify trading correctness for the
(currently negligible, ~3-user-scale) invocation cost.

**D3 — Repository implementations**: every port (`UserRepository`, `RefreshTokenRepository`, and
later `EntitlementRepository`/`IntegrationMetadataRepository`/`UsageCounterRepository`/audit) gets
exactly two implementations: `InMemory*` (unit tests only, never production, never a stand-in for
real integration testing) and `DynamoDb*` (the real implementation, used for both AWS production
and DynamoDB-Local integration testing). Domain/application code depends only on the port.

**D3a — DynamoDB data model strategy**: **final — separate tables per entity, not single-table
design**, for clarity/maintainability at this V1 scale. Single-table design may only be
reconsidered later if real access patterns, scale, or cost metrics justify it. The complete logical
roadmap (not all created now — each phase creates only what it needs):

| Table | Introduced by |
|---|---|
| Users | F002 |
| RefreshTokens | F002 |
| Integrations | F002 |
| Entitlements | F003 |
| Usage | F003 |
| ExecutionAudit | F003 |
| Subscriptions | future (Stripe phase, source doc Phase 12) |

F002 creates exactly Users, RefreshTokens, Integrations — nothing else, even though the full
roadmap is known now.

**D4 — `common-platform` scope**: a shared platform module — `UserId`/`User`, authentication ports,
`PasswordHasher`, token abstractions, entitlement/usage/integration-metadata *contracts*, repository
ports, shared platform value objects, platform-level application policies. It must **not** contain
Mailchimp/Lusha/Gmail/Meeting business logic, provider clients, or generic helper classes. AWS
implementations (DynamoDB, Secrets Manager, KMS) live in `common-platform`'s own
`infrastructure/aws` subpackage — same convention `common-core` already uses for
`MacOsKeychainSecretProvider` — not mixed into domain/application packages. Products may depend on
`common-platform`'s contracts (this is not the forbidden product↔product dependency); they must
never depend on each other.

**D5 — Filesystem rule for SaaS**: local filesystem paths remain fine for local development but
**must never be the cross-service handoff mechanism in production**. This directly targets the
current Lusha→Mailchimp xlsx handoff (`~/Downloads/prospect-automation/...`) — explicitly marked
**non-production architecture** below. Production handoff of larger files uses S3 with a stable
reference (`bucket/key`/`objectKey`/`exportId`); small structured payloads may pass inline. Not
implemented in F001-F004 (no S3 work needed yet) but tracked as a required future task before a
production Lusha↔Mailchimp chained flow exists.

**D6 — Production MCP must never start local processes**: every MCP adapter gets an explicit
LOCAL vs SAAS profile split. LOCAL keeps today's `localhost` default and `ensure_api_running`
process-spawning. SAAS calls only a configured HTTPS `aloApp` API endpoint and **contains no
process-spawning code path at all** (not merely disabled by a flag) so it structurally cannot leak
into production.

**D7 — Preserved from v1 (unchanged)**: four isolated product domains; Mailchimp/Lusha controllers
already thin; Gmail is a rebuild (not a migration), in Java, with multiple connected accounts per
user, V1 read-only; AWS CDK as IaC; Java as primary backend language; API Gateway + Lambda as the
execution target; no always-on Spring Boot in production; Stripe planned later; DynamoDB as the
control-plane DB; Secrets Manager + KMS as secret management; LLM client does NL understanding/MCP
orchestration; backend execution stays deterministic.

## 3. Revised Feature List & Dependency Order

| Order | Feature | Was (v1) | Est. Hours | Dependencies |
|---|---|---|---|---|
| 1 | **F001**: SaaS Auth Foundation | F001 (expanded) | 18h | None |
| 2 | **F002**: Minimal AWS Control Plane | *new* | 20.5h | F001 |
| 3 | **F003**: Mailchimp Lambda Vertical Slice | was F002 | 18h | F001, F002 |
| 4 | **F004**: Gmail SaaS Rebuild | was F003 | 15h | F001, F002, F003 |

**Renumbering**: v1's F002 (Mailchimp Lambda Skeleton) is now **F003** and has grown from a bare
skeleton into the full reference vertical slice (entitlement, usage, integration lookup, secret
resolution, audit). v1's F003 (Gmail) is now **F004**, additionally gated on F002 and F003 so it
reuses the established pattern instead of inventing its own. The new **F002** did not exist in v1
— it isolates exactly the AWS plumbing (DynamoDB, Secrets Manager, KMS, Lambda Authorizer) that a
first vertical slice needs, so F003 is "wire an already-working control plane to Mailchimp," not
"build the control plane and Mailchimp at once."

**Total**: ~71.5h across F001-F004 (v1 estimated ~36h for the equivalent three features — the
increase is the AWS control-plane work v1 had folded loosely into "Phase 2" plus the refresh-token
rotation/reuse-detection work D1 requires).

## 4. F001 — SaaS Auth Foundation (exact changes from v1) — ✅ IMPLEMENTED

See `epcc-progress.md` Session 5 for the implementation report (files, test results, deviations).
One deviation worth flagging here: the implementation request that triggered this work listed
`DynamoDbUserRepository` under "F001 scope," which contradicts this plan's D3 (F001 is AWS-free;
`DynamoDbUserRepository` is F002 task 1). D3 was followed as written — F001 shipped `InMemory*`
test doubles only, no AWS dependency — and the contradiction was reported rather than silently
resolved either way.

**Module**: `common/common-platform` (domain + application + ports + `InMemory*` adapters only —
no AWS yet) + `services/platform-service` (Spring Boot, locally testable). Concrete parameters:
access-token TTL 15 min; refresh-token absolute expiry 30 days, single-use rotation, family-based
reuse revocation (D1).

**What changed vs. v1**: the old task 6 ("local-dev UserRepository + integrations/secrets-ref
store, in-memory or DynamoDB Local") is removed — DynamoDB Local work moves entirely to F002 (D3),
and this feature's persistence is `InMemory*` only, explicitly unit-test-scoped. Five new tasks
were added for refresh-token domain modeling, rotation/reuse-detection, and the public
register/login/refresh/logout surface; the JWT task is narrowed to the exact claim set and TTL.

1. Scaffold `common/common-platform` (pom, package `com.cead.platform`) (1h) — Deps: none — Risk: Low
2. `User` domain model + `UserId` value object + `UserRepository` port (1h) — Deps: 1 — Risk: Low
3. `PasswordHasher` port + BCrypt impl (`spring-security-crypto` only, not full Spring Security)
   (1.5h) — Deps: 2 — Risk: Low
4. `AccessTokenService`: issue/validate JWTs, claims = `sub`/`iat`/`exp` only, 15-min TTL, rejects
   expired/malformed/bad-signature tokens (2h) — Deps: 2 — Risk: Medium (JWT library choice is a
   CODE-phase detail, not re-litigated here)
5. `RefreshToken` domain model (opaque random value + `familyId` for reuse-chain tracking) +
   `RefreshTokenRepository` port — the repository stores only a hash of the token, never the raw
   value (2h) — Deps: 2 — Risk: Medium
6. `RefreshTokenService`: issue (via `SecureRandom`), validate, rotate (atomically issue-new +
   invalidate-old), detect reuse of an already-rotated token and revoke the entire family, enforce
   the 30-day absolute expiry (2.5h) — Deps: 5 — Risk: Medium (reuse-detection correctness is the
   trickiest piece of this feature)
7. `InMemoryUserRepository` + `InMemoryRefreshTokenRepository` — documented in-code as
   unit-test-only, never production, never a local-integration stand-in (1h) — Deps: 2, 5 — Risk: Low
8. `services/platform-service`: `/api/v1/auth/{register,login,refresh,logout}` — all four are
   public routes with no Lambda Authorizer, since refresh/logout must work without a currently
   valid access token (D2) (2h) — Deps: 3, 4, 6, 7 — Risk: Low
9. Reusable access-token validation entry point in `common-platform`, exposing at minimum
   `userId` — this is the exact call F002's Lambda Authorizer wraps (1.5h) — Deps: 4 — Risk: Low
10. Tests — the 9 required scenarios: valid access token, expired access token, malformed token,
    invalid signature, valid refresh, expired refresh, revoked refresh, refresh-token rotation,
    reuse of an old rotated refresh token fails (3h) — Deps: 4, 6, 8 — Risk: Low

**Total: 18h** (was 12h in v1).

**Acceptance criteria (replaces v1's)**:
- Register/duplicate-email rejection, BCrypt hashing — unchanged from v1.
- Login returns an access JWT (15 min, `sub`/`iat`/`exp` only) and an opaque refresh token.
- Expired, malformed, or bad-signature access tokens are rejected.
- A valid refresh token issues a new access+refresh pair and invalidates the old refresh token.
- An expired or already-revoked refresh token is rejected.
- Reusing a rotated-away refresh token fails **and** revokes that token's entire family.
- Logout revokes the presented refresh token's family.
- No provider credentials, entitlement state, or sensitive data ever appear in a JWT claim.

## 5. F002 — Minimal AWS Control Plane (new, exact definition)

Everything the first production-style vertical slice needs and nothing beyond it — no Stripe, no
web UI, no usage dashboards.

1. `DynamoDbUserRepository` implementing F001's `UserRepository` port, in
   `common-platform/infrastructure/aws` (2h) — Deps: F001 — Risk: Low
2. `DynamoDbRefreshTokenRepository` — stores only the token hash + family metadata (1.5h) —
   Deps: F001 — Risk: Low
3. `SecretsManagerSecretProvider` implementing `common-core`'s existing `SecretProvider` port —
   reuses a port that already exists, no interface change needed (2h) — Deps: none — Risk: Low
4. KMS configuration for Secrets Manager — **final: the AWS-managed key** (`aws/secretsmanager`),
   **no customer-managed CMK for V1** (minimizes fixed cost/operational complexity at ~3 users; no
   compliance driver justifies a CMK yet). Leave the CDK secret construct's key reference as a
   parameter rather than hardcoding "no key," so a CMK can be substituted later without a schema or
   code redesign (2h) — Deps: 3 — Risk: Low
5. `JwtLambdaAuthorizerHandler` (in `services/platform-service`) — wraps F001 task 9's validation
   entry point, returns an IAM policy plus a principal context carrying at minimum `userId` (2.5h)
   — Deps: F001 task 9 — Risk: Medium
6. Thin Lambda handlers wrapping F001's register/login/refresh/logout use cases, following the
   `RetrievalServiceLambdaHandler` precedent (2h) — Deps: F001 task 8 — Risk: Low
7. `IntegrationMetadataRepository` port + `DynamoDb` implementation — stores a user's per-provider
   connection reference (e.g. `secretRef`, `status`); needed by F003/F004 to resolve which secret
   to load (2h) — Deps: none — Risk: Low
8. CDK stack: three separate DynamoDB tables — Users, RefreshTokens, Integrations (D3a, final) —
   Secrets Manager foundation using the AWS-managed key (D above), the four public auth Lambda
   functions wired to API Gateway, and the Authorizer Lambda function created and
   IAM-permissioned (read access to the signing-key secret only) — **but not yet attached to API
   Gateway** (2.5h) — Deps: 1, 2, 3, 5, 6, 7 — Risk: Medium
9. Contract test suite run against both `InMemory*` and `DynamoDb*` (DynamoDB Local) — proves the
   two implementations are interchangeable behind the same port (2h) — Deps: 1, 2 — Risk: Medium
10. Tests: Authorizer allows a valid JWT and denies expired/malformed/bad-signature tokens;
    DynamoDB repository round-trips for all three new tables (2h) — Deps: 5, 8 — Risk: Low

**Total: 20.5h.**

**Phase-boundary decision (not an F002 gap):** the CDK `TokenAuthorizer`/
`AWS::ApiGateway::Authorizer` construct is deferred to F003. AWS CDK's `TokenAuthorizer` L2
construct hard-fails synthesis if it is not attached to at least one API Gateway Method — confirmed
empirically by actually running `mvn test` against the real CDK library, not assumed — and F002 has
no protected route to attach it to: all four routes here (register/login/refresh/logout) are
deliberately public (D2). Rejected alternatives: protecting one of the four public routes (breaks
login/refresh — you can't hold a JWT before logging in) and adding an artificial endpoint solely to
give the Authorizer somewhere to attach (out of F002's scope). F003 creates the `TokenAuthorizer`
backed by this same `JwtLambdaAuthorizerHandler` and attaches it to the first Mailchimp Method —
see F003 task 1 below, now the explicit first infrastructure task of that feature.

**Acceptance criteria**:
- `DynamoDb*` repositories satisfy the exact same port contract as their `InMemory*` counterparts.
- Secrets Manager values are never logged, never returned to an MCP client, never placed in a JWT.
- `JwtLambdaAuthorizerHandler` is implemented, tested, packaged, provisioned as a Lambda function,
  and ready for attachment to the first protected API Gateway Method in F003 — covering: valid JWT
  accepted with the correct canonical `userId` produced; expired/malformed/bad-signature JWT
  rejected; missing `Authorization` header rejected; wrong auth scheme rejected; no entitlement,
  subscription, or usage data ever placed in the Authorizer context; no response caching will be
  used once it is attached in F003 (cache TTL = 0).
- A user's integration reference (e.g. Mailchimp `secretRef`) can be looked up by
  `(userId, provider)`.
- The whole slice (minus the not-yet-attached Authorizer, see above) deploys via CDK with no manual
  console steps.

## 6. F003 — Mailchimp Lambda Vertical Slice (renumbered from v1's F002, expanded) — ✅ CODE COMPLETE / FROZEN

See `epcc-progress.md` Sessions 8-9 for the full implementation report and its subsequent status
correction (files, test results, deviations). One deviation worth flagging here: subtask 11's
"minimal DynamoDB audit write per call" was initially missed during implementation (the response
envelope was built, but no audit table/write) and caught before this feature was reported complete
— a sixth DynamoDB table (`aloapp-audit`, partition `userId`/sort `executionId`, write-only grant)
plus an `AuditRepository` port were added to close that gap.

**Final status, three separate axes (do not conflate them):**
- **F003 CODE: COMPLETE / FROZEN.** Handlers, entitlement/usage/audit, secret resolution, response
  envelope, MCP local/saas split — all implemented and tested per Session 8.
- **F003 CDK/infrastructure wiring: COMPLETE.** The `TokenAuthorizer` is created and attached to
  exactly the two Mailchimp Methods; proven via CDK `Template` assertions (`CUSTOM` auth type, a
  real `AuthorizerId`, TTL=0, the 4 auth routes still `NONE`). This is accepted as the F003
  implementation-level proof.
- **F003 live AWS verification: PENDING.** No real deployed AWS invocation has yet proven that (1)
  an invalid access token cannot reach the Mailchimp Lambda, (2) a valid access token reaches it,
  (3) the canonical `userId` propagates through the real, deployed API Gateway Authorizer context.
  The CDK-assertion proof above is structural/synthesis-time only, not a live call. This is
  tracked as a deferred deployment-verification task (see `epcc-features.json`'s `deferred` array)
  and is **not a blocker for F004** or any other feature.
- **Mailchimp commercial quota: PENDING PRODUCT DECISION.** `MAILCHIMP_MONTHLY_REQUEST_LIMIT` has
  no invented default, by design — `EnvUsageLimitProvider` fails fast until an operator configures
  a real number. Until then, a real SaaS Mailchimp deployment cannot execute billable requests
  successfully. This does not invalidate the generic `UsageChecker`/`UsageCounterRepository`
  implementation, which is complete, tested, and product-agnostic.

**Target final request path** (this is the reference pattern F004, and later Lusha, must follow):

```
MCP -> API Gateway -> Lambda Authorizer -> authenticated userId -> Mailchimp Lambda
   -> entitlement check -> usage check -> integration lookup (DynamoDB)
   -> secret lookup (Secrets Manager) -> Mailchimp API -> structured response
   -> audit / executionId
```

No full Spring Boot runtime, no local Keychain dependency, no local-filesystem cross-product
dependency, no second LLM in the backend, in this path.

**Task 1-2 are F003's explicit first infrastructure work** — completing the phase-boundary
decision made in F002 (§5): the `TokenAuthorizer` construct did not exist before this feature.

1. CDK: create the API Gateway `TokenAuthorizer` backed by the existing F002
   `JwtLambdaAuthorizerHandler`, cache TTL = 0 (D2a, final) (0.5h) — Deps: F002 task 8 — Risk: Low
2. Add AWS Lambda Java deps to `mailchimp-service`, following `RetrievalServiceLambdaHandler`'s
   shape (1h) — Deps: none — Risk: Low
3. `MailchimpExportLambdaHandler`/`MailchimpImportLambdaHandler` — receive the already-
   authenticated principal from the Authorizer context, no JWT parsing here (2h) — Deps: 2, F002
   task 5 — Risk: Medium
4. Minimal `EntitlementRepository`/`EntitlementPolicy` (per-product boolean-or-similar entitlement
   record, DynamoDB-backed) (2h) — Deps: F002 — Risk: Low
5. Minimal `UsageCounterRepository` with an atomic per-product monthly-counter increment
   (DynamoDB) (2h) — Deps: F002 — Risk: Medium (atomicity under concurrent calls)
6. Integration lookup: read the user's Mailchimp `secretRef` via F002's
   `IntegrationMetadataRepository` (1h) — Deps: F002 task 7 — Risk: Low
7. Secret resolution via `SecretsManagerSecretProvider` (F002), replacing the Keychain call in
   this path — requires introducing a `saas`/`lambda` Spring profile in `mailchimp-service` so the
   existing `MacOsKeychainSecretProvider` wiring isn't used here (see §7 contradictions) (1.5h) —
   Deps: F002 task 3 — Risk: Medium
8. Wire the existing `ExportMailchimpCampaignsUseCase`/`ImportContactsFromFileUseCase` unchanged
   (0.5h) — Deps: 3-7 — Risk: Low
9. CDK: attach Mailchimp Lambdas behind API Gateway, with the `TokenAuthorizer` from task 1
   attached to those Methods — the first Methods in this stack to actually use it (2h) — Deps: 1,
   3 — Risk: Low
10. CDK assertions proving the protected Mailchimp Method references the `TokenAuthorizer` (1h) —
    Deps: 9 — Risk: Low
11. Structured response envelope (`success`/`data`/`usage`/`warnings`/`executionId`) + a minimal
    DynamoDB audit write per call (1.5h) — Deps: 3 — Risk: Low
12. `mailchimp-mcp`: add the SaaS profile from D6 (HTTPS-only, no `ensure_api_running`, no
    localhost default); LOCAL profile unchanged (1.5h) — Deps: none — Risk: Low
13. Local test harness (SAM local or a manual event JSON with a stubbed authorizer context) (1h)
    — Deps: 1-11 — Risk: Low
14. Integration/proof test: an invalid access token cannot reach the Mailchimp Lambda, and a valid
    token's `userId` propagates all the way through — the first real infrastructure-level, not just
    unit-level, proof of the Authorizer (1.5h) — Deps: 9 — Risk: Medium
15. Tests: full path including entitlement-denied, usage-exhausted, missing-secret, and provider-
    error normalization (2h) — Deps: 1-11 — Risk: Low

**Total: 21.5h** (was 18h — +3.5h for the Authorizer-attachment work deferred here from F002: tasks
1, 10, and 14).

## 7. F004 — Gmail SaaS Rebuild (renumbered from v1's F003) — ✅ IMPLEMENTED

Content unchanged from v1's design (per D7: rebuild in Java, real per-user/per-connected-account
OAuth, read-only V1) — only the dependency and one task changed:

- **Dependencies now**: F001, F002, **and F003** (previously only F001) — Gmail must reuse the
  entitlement/usage/integration/secret/audit pattern F003 establishes, not invent its own.
- **New task**: `mcp/gmail-mcp` ships with the LOCAL/SAAS profile split (D6) from day one, since
  there is no pre-existing local-only Gmail MCP behavior to retrofit later (+1h).

Full task list unchanged otherwise — see v1 content in git history, §4b. **Total: 15h** (14h + 1h
for the profile split).

**Implementation note (2026-09-13):** see `epcc-progress.md`'s F004 session for the full report.
Two corrections against this section, both documented rather than silently made:

1. **The "LOCAL/SAAS profile split" line above turned out wrong once F004 was actually specified in
   detail.** The concrete implementation request explicitly established Gmail has no local mode at
   all — unlike Mailchimp/Lusha, it never had a working local Node/Java path before this feature —
   so `gmail-mcp` was built SaaS-only, no `ALOAPP_MODE` split. `mcp/email-mcp` (Python) remains the
   separate local/personal tool this plan always intended to keep alongside it.
2. **A genuine F002 frozen-model incompatibility was found and fixed before Gmail-specific work
   began**: F002's `IntegrationMetadataRepository` was hard-keyed one record per (userId,
   provider) — too narrow for Gmail's multi-account requirement. Generalized to (userId,
   integrationId) with `provider` as a separate queryable field (a new `provider-index` GSI) —
   approved exception to the freeze, not a new architecture. Mailchimp's own call site is
   unchanged. See the dedicated refactor commit and `epcc-progress.md`.

Both are also recorded in `epcc-features.json`'s F004 entry (`_deviation` fields).

## 8. Architecture Decisions — Closed (v3)

All five items previously open here are now final, per your explicit direction. None are
revisited absent a concrete technical blocker discovered during implementation.

1. **KMS**: AWS-managed key for Secrets Manager, no customer-managed CMK for V1. Architecture does
   not preclude migrating to a CMK later (F002 task 4).
2. **DynamoDB**: separate tables per entity, not single-table design. Full 7-table roadmap
   documented (D3a); each phase creates only the tables it needs (F002: Users, RefreshTokens,
   Integrations).
3. **Token lifetimes**: access JWT TTL = 15 minutes; refresh token TTL = 30 days, hash-only
   storage, rotate-on-use, reuse detection, family-wide revocation on logout (D1, final).
4. **Public auth routes**: `/register`, `/login`, `/refresh`, `/logout` skip the Authorizer at the
   gateway boundary, but are not unauthenticated — `/refresh` and `/logout` validate the supplied
   refresh token against server-side state directly (D2, final). Every other current and future
   product/business endpoint requires the Authorizer unless a specific future endpoint documents a
   genuinely different security model (e.g. Stripe webhook signature verification) at the time
   that endpoint is actually built — never added silently.
5. **Lambda Authorizer caching**: disabled for V1, cache TTL = 0 (D2a, final).

**No concrete repository or AWS blocker exists that prevents starting F001.** F001 has no AWS
dependency at all (it's `InMemory*`-only per D3); F002 is where these five decisions actually take
effect in code and CDK.

## 9. Risks

| Risk | Impact | Mitigation |
|---|---|---|
| Lambda Authorizer caching serves a stale authorization decision | H | Final: authorizer response caching disabled for V1 (cache TTL=0, D2a) — every request is re-evaluated |
| Refresh-token theft/replay | H | Hash-only server-side storage, single-use rotation, family-wide revocation on reuse detection, 30-day absolute expiry (D1) |
| DynamoDB Local behavior diverges from real AWS DynamoDB | M | Run the same port-contract test suite against DynamoDB Local *and* a real dev-account table before any production cutover (F002 task 9) |
| `common-platform` becomes over-coupled / a dumping ground | M | Enforce D4's inclusion/exclusion list via review; gate merges on a `mvn dependency:tree` check showing zero provider-SDK dependency from `common-platform` |
| Filesystem-based Lusha→Mailchimp workflow is invalid in serverless production | M | Explicitly marked non-production (D5); tracked as a required task before a future Lusha vertical slice ships |
| Local MCP lifecycle behavior (`ensure_api_running`, localhost) leaks into production MCP config | M | LOCAL/SAAS profile split with the process-spawning code path structurally absent (not just flagged off) from the SAAS build (D6) |
| Secrets Manager/KMS cost disproportionate for 3 users | L | Final: AWS-managed KMS key, no CMK, for V1 — roughly $1-2/month total at this scale; architecture allows a later CMK swap without redesign |
| CDK-in-Java tooling friction | M | Fall back to CDK-TypeScript if it stalls Phase 2/F002 task 8 (unchanged from v1) |

## 10. Contradictions With the Actual Repository

- `mailchimp-service`'s Spring config wires `MacOsKeychainSecretProvider` directly today, with no
  profile mechanism to swap it — F003 task 6 introduces a `saas`/`lambda` profile so
  `SecretsManagerSecretProvider` is selected in that path instead, without touching the existing
  local/Keychain path.
- `mailchimp-mcp`/`lusha-mcp`'s `ensure_api_running` spawning logic is unconditional today (no
  LOCAL/SAAS distinction exists at all) — directly contradicts D6; F003 task 10 fixes this for
  Mailchimp, the same fix applies to `lusha-mcp` whenever Lusha gets its own vertical slice.
- The current Lusha→Mailchimp xlsx handoff via `~/Downloads/prospect-automation/...` directly
  contradicts D5 — confirmed non-production, tracked as a future task (§2 D5) rather than fixed now.
- `common-core`'s `ExecutionLogger` writes only to a local `execution.log` file — F003 task 9 adds
  the first real DynamoDB-persisted audit trail; this was already flagged in v1 §3 and now has a
  concrete task home.
- No contradiction found for D3/D4 — `SecretProvider` being an existing port interface, and
  `common-core`'s existing `infrastructure/` subpackage convention, both already match the pattern
  these decisions require.

**`EPCC_EXPLORE.md`**: no correction needed — it describes the current repo state, which none of
these decisions change; it remains accurate as-is.
