# EPCC Progress Log

## Session 1: EXPLORE - 2026-09-12
**Target**: Whole repository (no specific area given)
**Thoroughness**: Medium (default)
**Output**: EPCC_EXPLORE.md

### Areas Explored
- All four domains (Mailchimp, Lusha, Meeting Knowledge Assistant, email-mcp): layering, error
  handling, testing patterns, secrets strategies, MCP adapters.

### Key Patterns Found
- Shared `ErrorCode`/`GlobalExceptionHandler`/retry/dedup/export primitives: `common/common-core`
- Mirrored `Command -> UseCase -> Client` chains: `common/common-mailchimp`, `common/common-lusha`
- Thin Node MCP adapters with `ensure_api_running`: `mcp/{mailchimp,lusha,knowledge}-mcp`

### Handoff Notes
- Ready for: PLAN phase
- Gaps flagged: no CI/workflow files inspected, no Java linter/formatter config found,
  `common-knowledge`'s `SecretSource` extension point unused/unwired

### Git State
- Branch: main
- Clean: no (README.md modified, pre-existing before this session)

---

## Session 2: PLAN - 2026-09-12

### Summary
User supplied a pre-existing SaaS V1 architecture document
(`~/Downloads/aloApp_SaaS_V1_Codex_Plan.md`) and asked for it to be grounded in actual code
details, with questions/gaps surfaced. Produced `EPCC_PLAN.md` answering the source doc's own
§34 "First Codex Task" checklist against real files, found and resolved 4 open decisions with the
user, and finalized `epcc-features.json`.

### Plan Overview
- **Total features**: 3 (F001 Auth Foundation, F002 Mailchimp Lambda Skeleton, F003 Gmail SaaS
  Rebuild)
- **Total subtasks**: 21
- **Estimated effort**: ~36h (F001: 12h, F002: 10h, F003: 14h)
- **Critical path**: F001 blocks both F002 and F003; F002 and F003 are otherwise independent of
  each other

### Key Findings (code-grounded corrections to the source doc)
- Mailchimp/Lusha controllers are already thin (use-case extraction the source doc assumed was
  needed is already done)
- No auth/JWT/Spring Security code exists anywhere - Phase 1 is fully greenfield
- `SecretProvider` is already a port interface - an AWS impl is additive, not a refactor
- A Lambda precedent already exists: `RetrievalServiceLambdaHandler` in knowledge-retrieval-service
- Gmail (`mcp/email-mcp`) hardcodes 3 personal accounts with no per-user OAuth model at all -
  "migrate Gmail" in the source doc is actually a full rebuild

### Decisions Made (user-confirmed)
1. Gmail: full rebuild now (in scope, not deferred), unify stack in Java, real per-user/
   per-connected-account OAuth model (not hardcoded accounts)
2. Control-plane module shape: `common/common-platform` + `services/platform-service`
3. IaC tooling: AWS CDK (Java preferred, TypeScript as fallback)
4. Implementation continues in this session via `/epcc-code`

### Implementation Order
1. F001: SaaS Auth Foundation (no dependencies)
2. F002: Mailchimp Lambda Skeleton (depends on F001)
3. F003: Gmail SaaS Rebuild (depends on F001; independent of F002)

### Risk Assessment
| Risk | Impact | Mitigation |
|---|---|---|
| CDK-in-Java tooling friction | M | Fall back to CDK-TypeScript if it stalls |
| Gmail Java port misses a Python-version edge case | M | Keep email-mcp's Python tests as behavioral reference |
| Local-dev integrations/secrets store diverges from real Phase 3/4 AWS schema | M | Design its interface to match source doc §10/§11 now |
| No CI pipeline found in this repo | L | Add before Phase 8 (production migration), not urgent yet |

### Next Session
Begin implementation with `/epcc-code F001` (SaaS Auth Foundation - no dependencies, unblocks
both other features).

---

## Session 3: PLAN REVISION (v2) - 2026-09-12

### Summary
Before any code was written, user supplied 10 confirmed architecture decisions (JWT/refresh-token
design, API Gateway Lambda Authorizer boundary, repository-implementation pattern, common-platform
scope, SaaS filesystem rule, production-MCP rule, near-term reordering, risk additions) and asked
for `EPCC_PLAN.md`/`epcc-features.json` to be updated before implementation starts. No source code
was touched this session - planning artifacts only.

### What Changed
- **F001** (SaaS Auth Foundation) expanded 12h -> 18h: added refresh-token domain model, rotation,
  family-based reuse-detection, logout endpoint, and the 9 required test scenarios. Access-token
  TTL fixed at 15 min; refresh-token expiry fixed at 30 days (both flagged confirmable, not
  blocking).
- **F002** (Minimal AWS Control Plane) is new - 20.5h. Inserted between old F001 and old F002 to
  isolate DynamoDB/Secrets Manager/KMS/Lambda-Authorizer plumbing from the Mailchimp slice itself.
- **F003** (was F002, Mailchimp Lambda Skeleton) renumbered and expanded 10h -> 18h: now the full
  reference vertical slice (entitlement, usage, integration lookup, secret resolution, audit) that
  Lusha/Gmail must copy, not a bare skeleton.
- **F004** (was F003, Gmail SaaS Rebuild) renumbered, dependencies extended to include F002 and
  F003 (must reuse the pattern F003 establishes), +1h for shipping its LOCAL/SAAS MCP profile
  split from day one.
- **New total**: ~71.5h across F001-F004 (was ~36h for the equivalent v1 scope).
- `EPCC_EXPLORE.md`: no correction needed - it describes current repo state, unaffected by these
  decisions.

### Contradictions Found With Current Code
- `mailchimp-service` wires `MacOsKeychainSecretProvider` directly with no profile mechanism to
  swap it - F003 task 6 adds a `saas`/`lambda` Spring profile.
- `mailchimp-mcp`/`lusha-mcp`'s `ensure_api_running` spawning is unconditional today (no LOCAL/SAAS
  split exists yet) - directly violates the new production-MCP rule; fixed for Mailchimp in F003
  task 10, same fix needed later for Lusha.
- Current Lusha->Mailchimp xlsx handoff via local filesystem directly violates the new SaaS
  filesystem rule - confirmed non-production, tracked as a deferred task (see
  `epcc-features.json`'s `deferred` array) rather than fixed now.

### Open Decisions (do not block F001, matter starting at F002)
1. KMS key strategy for Secrets Manager (default AWS-managed vs. customer-managed CMK) -
   recommended default AWS-managed for V1
2. DynamoDB table granularity (separate tables per entity, assumed, vs. single-table design)
3. Confirm/override the 15-min access-token TTL and 30-day refresh-token expiry
4. Confirm register/login/refresh/logout as public (non-Authorizer) routes
5. Confirm disabling Lambda Authorizer response caching for V1

### Next Session
Begin implementation with `/epcc-code F001` (unchanged - none of the open decisions above block
it). Revisit the 5 open decisions before starting F002.

---

## Session 4: PLAN CLOSURE (v3) - 2026-09-12

### Summary
User issued final, non-negotiable resolutions for the 5 decisions left open in Session 3: KMS
strategy, DynamoDB data-model strategy, token expiration values, public-auth-route semantics, and
Lambda Authorizer caching. `EPCC_PLAN.md` and `epcc-features.json` updated accordingly. No source
code touched.

### Decisions Closed (final, not to be revisited absent a technical blocker)
1. KMS: AWS-managed key (`aws/secretsmanager`) for V1, no customer-managed CMK. CDK secret
   construct leaves the key reference parameterized so a CMK can be substituted later without a
   redesign.
2. DynamoDB: separate tables per entity, not single-table. Full 7-table roadmap recorded (Users,
   RefreshTokens, Integrations, Subscriptions, Entitlements, Usage, ExecutionAudit) with each
   table assigned to the phase that actually needs it - F002 creates only Users, RefreshTokens,
   Integrations.
3. Token lifetimes: access JWT 15 min, refresh token 30 days - fixed values used consistently in
   code, config, docs, and tests.
4. Public auth routes: `/register`, `/login`, `/refresh`, `/logout` skip the Authorizer at the
   gateway boundary but are not unauthenticated - `/refresh`/`/logout` validate the refresh token
   against server-side state directly. All other endpoints require the Authorizer; future
   exceptions (e.g. Stripe webhook signature verification) must be explicitly documented when that
   endpoint is actually built, never added silently.
5. Lambda Authorizer response caching: disabled for V1 (TTL=0). Authorizer returns identity
   (`userId`) only - never caches or resolves entitlement/subscription state.

### Blockers Found
None. F001 has no AWS dependency (InMemory-only per D3); all five decisions take effect starting
at F002, not F001.

### Next Session
`/epcc-code F001` - all architecture decisions for F001 and F002 are now closed.

---

## Session 5: CODE (F001) - 2026-09-12

### Summary
Implemented F001 (SaaS Auth Foundation) exactly per the approved plan, F002/F003/F004 untouched.
Before coding, corrected wording in `EPCC_PLAN.md` that could be misread as F003's entitlement/
usage work already existing (it does not) - see that file's top banner and its Session-3-referenced
correction note.

### Files Changed
- `pom.xml` - added `common/common-platform` and `services/platform-service` modules
- `common/common-platform/` - new module: `pom.xml` + domain (`user`, `token`) + application
  (`auth`) + `config` + `infrastructure` (`security`, `token`) main sources, plus `support`
  (InMemory test doubles) and unit tests under `src/test/java`
- `services/platform-service/` - new module: `pom.xml`, `PlatformServiceApplication`, `api`
  (`AuthController`, `PlatformExceptionHandler`, `dto/*`), `application.yml`, controller tests

### Architecture Implemented
- `common-platform`: `User`/`UserId`/`UserRepository`/`PasswordHasher` (domain/user);
  `RefreshToken`/`RefreshTokenRepository`/`AccessTokenService`/`AccessTokenClaims`/
  `RefreshTokenGenerator`/`RefreshTokenHasher` (domain/token); `RegisterUserUseCase`/`LoginUseCase`/
  `RefreshUseCase`/`LogoutUseCase`/`RefreshTokenService`/`TokenPair` (application/auth);
  `BCryptPasswordHasher`/`JwtAccessTokenService` (jjwt 0.12.6, HS256)/
  `SecureRandomRefreshTokenGenerator` (256-bit)/`Sha256RefreshTokenHasher` (infrastructure).
  15-min access TTL, 30-day refresh TTL, single-use rotation with family-wide reuse-detection
  revocation - all per D1 (final).
- `platform-service`: `AuthController` (`/api/v1/auth/{register,login,refresh,logout}`, all public
  at this layer per D2 - no Authorizer exists yet, none was added), `PlatformExceptionHandler`
  (self-contained error shape, deliberately not common-core's `ErrorCode` - that reconciliation is
  the still-open MCP-contracts gap, out of scope here).
- No AWS dependency anywhere in this code - `InMemory*` repositories live in
  `common-platform/src/test/java`, never on the main classpath. `platform-service` cannot start
  end-to-end yet (no production repository bean exists) - this is expected per F002 being unbuilt.

### Tests Added
22 tests, all passing: `JwtAccessTokenServiceTest` (4: valid, expired, malformed, bad signature),
`RefreshTokenServiceTest` (6: new session, rotation, expiry, reuse-detection + family revocation,
logout-then-refresh, unknown token), `RegisterUserUseCaseTest` (3), `LoginUseCaseTest` (3),
`AuthControllerTest` (6, `@WebMvcTest` with mocked use cases).

### Build/Test Results
`mvn -pl common/common-platform,services/platform-service -am install`: BUILD SUCCESS, 22/22 tests
passing. Full-reactor `mvn test -fae`: `common-core`, `common-lusha`, `common-mailchimp`,
`common-platform`, `mailchimp-service`, `lusha-service`, `platform-service` all SUCCESS;
`common-knowledge` fails as before (pre-existing JDK17-vs-21 constraint, unrelated to this work) -
no regression introduced.

### Deviations From the Approved Plan
1. The implementation request listed `DynamoDbUserRepository` under "F001 scope," contradicting
   D3/F002-task-1 in the approved plan. Resolved by following D3 as written (F001 stayed AWS-free)
   rather than silently expanding scope either way - flagged to the user in the completion report.
2. Skipped a full cross-module `@SpringBootTest` HTTP-integration test (would need a test-jar
   dependency from `platform-service` on `common-platform`'s test sources); business logic is
   covered by `common-platform`'s unit tests and HTTP wiring by `AuthControllerTest`'s `@WebMvcTest`
   slice with mocked use cases instead. `common-platform`'s `pom.xml` already has the `test-jar`
   plugin execution wired in case this is wanted for F002's own integration tests.

### New Blockers Discovered
None. `platform-service` compiles and its own tests pass; it simply cannot run as a standalone
deployed service yet (no production repository bean), which is the expected state before F002.

### Next Session
F002 (Minimal AWS Control Plane) is next per implementation order - not started.

---

## Session 6: F001 FREEZE - 2026-09-12

### Summary
User approved F001 as implemented, confirmed `DynamoDbUserRepository` stays out of F001 (F002 as
planned) and the skipped cross-module `@SpringBootTest` is accepted, then asked for one final
verification before freezing: refresh-token family semantics across multiple simultaneous sessions
for the same user (e.g. laptop + mobile).

### Verification Performed
Read `RefreshTokenService` and `InMemoryRefreshTokenRepository` end to end:
- `startNewSession` mints a fresh `familyId` (UUID) on every call - each login/session gets its
  own family.
- `rotate` reuses the existing token's `familyId` - rotation never crosses families.
- Reuse detection and logout both call `repository.revokeFamily(familyId)`, which filters strictly
  by `familyId` equality with no per-user sweep - neither path can touch a different family, even
  for the same user.
- No "revoke all sessions for a user" method exists anywhere, confirming "logout all devices" is
  correctly NOT part of F001.

This matched the required semantics exactly, but no existing test exercised two simultaneous
families for one user - added two tests to `RefreshTokenServiceTest` to prove it concretely rather
than rely on code reading alone:
- `logoutOnOneSessionDoesNotRevokeAnUnrelatedSessionForTheSameUser` (the laptop/mobile logout example)
- `reuseDetectionInOneFamilyDoesNotRevokeAnUnrelatedFamilyForTheSameUser` (the reuse-detection example)

### Build/Test Results
`mvn -pl common/common-platform,services/platform-service -am install`: BUILD SUCCESS, **24/24**
tests passing (18 in common-platform, up from 16; 6 in platform-service, unchanged).

### F001 Status: ✅ COMPLETE AND FROZEN
No further changes to F001 planned. `DynamoDbUserRepository` and the cross-module integration test
remain explicitly out of scope, per this approval.

### Next Session
Begin F002 (Minimal AWS Control Plane) - not started yet, per explicit instruction not to begin it
in this session.

---

## Session 7: F002 (Minimal AWS Control Plane) - 2026-09-12

### Summary
Implemented F002 in full: DynamoDB repository adapters, Secrets Manager adapter, the Lambda
Authorizer handler, four thin auth Lambda handlers, and a standalone CDK app. F001 was not
modified. Hit one genuine architecture blocker mid-implementation (CDK's `TokenAuthorizer`
construct refuses to synthesize unattached to any Method, and F002 has no protected route) -
stopped and reported it per the user's explicit process rather than deciding unilaterally; user
approved deferring the Authorizer's API-Gateway attachment to F003, documented as an intentional
phase boundary, not an F002 gap.

### Files Changed
- `common/common-platform`: new `domain/integration/*` (IntegrationMetadata, IntegrationStatus,
  IntegrationMetadataRepository), `domain/secret/*` (SecretStore, SecretNotFoundException),
  `config/PlatformAwsProperties`, `infrastructure/aws/*` (DynamoDbClientConfig,
  SecretsManagerClientConfig, UserItem/RefreshTokenItem/IntegrationItem, the three
  `DynamoDb*Repository` adapters, SecretsManagerSecretStore,
  SecretsManagerJwtSigningKeyEnvironmentPostProcessor + `META-INF/spring.factories`), plus
  `SecretsManagerSecretStoreTest` and three `*IT.java` DynamoDB Local integration tests
- `services/platform-service`: new `lambda/*` package (PlatformDependencies, LambdaJson,
  LambdaResponses, Register/Login/Refresh/LogoutLambdaHandler, JwtLambdaAuthorizerHandler) + their
  unit tests; pom.xml gained aws-lambda-java-core/-events and the maven-shade-plugin (produces a
  `-aws` classifier uber-jar for Lambda deployment)
- `infra/platform-cdk` (new, standalone Maven module, NOT in the root reactor): PlatformCdkApp,
  PlatformStack, PlatformStackTest (7 CDK-assertion tests)
- Root `pom.xml`: added `awssdk.version`/`testcontainers.version` properties

### AWS Resources Introduced (via CDK)
3 DynamoDB tables (Users with email-index GSI, RefreshTokens with token-hash-index + family-index
GSIs, Integrations with userId+provider composite key), all PAY_PER_REQUEST/RemovalPolicy.RETAIN;
1 Secrets Manager secret (JWT signing key, placeholder value, AWS-managed KMS key, no CMK); 5
Lambda functions (register/login/refresh/logout + authorizer, Java 17, pointed at
platform-service's shaded jar); 1 API Gateway REST API with 4 public routes. No
`AWS::ApiGateway::Authorizer` resource yet - see phase-boundary decision.

### Repository Adapters Implemented
`DynamoDbUserRepository`, `DynamoDbRefreshTokenRepository`, `DynamoDbIntegrationMetadataRepository`
- all verified against real DynamoDB Local (not just compiled), see Blockers below for how.

### Lambda Authorizer Behavior
`JwtLambdaAuthorizerHandler`: TOKEN-type, extracts the Bearer token, validates via
`AccessTokenService`, builds an Allow IAM policy with `principalId`/`context.userId` on success;
throws (→ API Gateway 401) on any failure (missing header, wrong scheme, expired, malformed, bad
signature). No entitlement/subscription/usage data ever enters its context. 6/6 required scenarios
tested. Not yet attached to API Gateway - deferred to F003 per the phase-boundary decision.

### Auth Lambda Behavior
Four handlers (`Register/Login/Refresh/LogoutLambdaHandler`), each parsing the API Gateway proxy
event, building the existing F001 command, calling the existing F001 use case, and mapping the
result/exception to a response - zero duplicated business logic. Error mapping mirrors
`PlatformExceptionHandler`'s HTTP-path codes for consistency.

### IAM Model
Each auth Lambda's execution role gets `grantReadWriteData` on Users + RefreshTokens (not
Integrations - unused until F003+) and `grantRead` on the signing-key secret. The Authorizer
function gets only `grantRead` on the secret - no DynamoDB access at all, since it never performs
a DynamoDB operation. A CDK test asserts no IAM policy statement in the whole stack uses a
wildcard `Resource`.

### Tests and Build Results
49 new tests. `mvn test` (unit only, no Docker) on common-platform + platform-service: 22 + 21
passing. `infra/platform-cdk`'s own `mvn test`: 7/7 passing (synth succeeds; 3 tables on-demand
billing; Authorizer function exists with 0 `AWS::ApiGateway::Authorizer` resources; all 4 routes
have `AuthorizationType: NONE`; 5 Lambda functions; 1 secret; no wildcard IAM resources).
Full-reactor `mvn test -fae`: common-core/common-lusha/common-mailchimp/common-platform/
mailchimp-service/lusha-service/platform-service all SUCCESS (173 tests); common-knowledge fails
as before (pre-existing JDK17-vs-21 constraint, unrelated).

**DynamoDB Local blocker, resolved for verification purposes**: Testcontainers 1.21.3's bundled
docker-java client cannot negotiate with this sandbox's Docker Engine 29.7.2 (`client version 1.32
is too old` - a known, actively-tracked upstream Testcontainers issue, confirmed via GitHub
#11212, not a defect in this code). The three `*IT.java` classes are written correctly against
Testcontainers (portable, will work in most real environments/CI) but could not be *executed* via
Testcontainers in this sandbox. Verified them for real instead by starting DynamoDB Local directly
via the Docker CLI (bypassing Testcontainers' broken client), temporarily pointing the same test
code at that container, confirming 14/14 pass against the real DynamoDB wire protocol, then
reverting the test files to their proper Testcontainers-based form before committing.

### Deviations From the Approved Plan
1. Built common-platform's own `SecretStore` port (store/retrieve/delete) + `SecretsManagerSecretStore`
   instead of reusing common-core's `SecretProvider` (read-only, Keychain-shaped) - Secrets Manager
   needs write capability for storing user-submitted provider credentials, which `SecretProvider`
   was never designed for.
2. "Contract test suite run against both InMemory and DynamoDB Local" was satisfied as two separate
   test suites covering the same behavioral contract, not one shared parameterized test class.
3. **Architecture decision, stopped and reported, user-approved**: CDK's `TokenAuthorizer` cannot
   synthesize unattached to a Method; deferred its creation/attachment to F003 rather than
   protecting a public auth route or adding an artificial endpoint. F002's acceptance criteria and
   F003's task list were both updated to reflect this as an intentional phase boundary.
4. `services/platform-service`'s shaded Lambda jar is ~84MB (bundles Spring Boot's web stack even
   though the Lambda handlers don't use Spring) - functionally fine, but a good future optimization
   (e.g. a leaner Lambda-only module) rather than something fixed now.

### New Blockers Discovered
None blocking. The Testcontainers/Docker-29.x incompatibility (above) is an environment/tooling
constraint outside this codebase, worked around for verification, and will self-resolve once
Testcontainers ships its fix or the sandbox's Docker version changes.

### F002 Status: ✅ COMPLETE
Every completion criterion is satisfied except full end-to-end Authorizer attachment, which is
explicitly and intentionally F003's first task (see EPCC_PLAN.md §5's phase-boundary note).

### Next Session
F003 (Mailchimp Lambda Vertical Slice) is next - not started, per explicit instruction not to begin
it in this session. Its first two tasks are now: (1) create the CDK TokenAuthorizer backed by
F002's JwtLambdaAuthorizerHandler with cache TTL=0, (2) attach it to the first Mailchimp Method.

---

## Session 8: F003 (Mailchimp Lambda Vertical Slice) - 2026-09-12

### Summary
Implemented the reference AWS execution pattern every later product (Lusha, Gmail) must follow:
MCP -> API Gateway -> Lambda Authorizer -> userId -> Mailchimp Lambda -> entitlement check -> usage
check -> integration lookup -> secret lookup -> Mailchimp API -> structured response -> audit. The
CDK `TokenAuthorizer` deferred by F002 was created here and attached to exactly the two Mailchimp
Methods - its first real attachment. `ExportMailchimpCampaignsUseCase`/`ImportContactsFromFileUseCase`
are reused completely unchanged.

### Files Changed
- `common/common-platform`: `domain`/`application`/`infrastructure` for `entitlement` (fail-closed
  `EntitlementChecker`), `usage` (`UsageChecker` - period-keyed atomic counter, 10%-remaining
  warning), and `audit` (write-only `AuditRepository`, added mid-session - see Deviations);
  `response/` (`SaasSuccessResponse`/`SaasErrorResponse`/`SaasError`/`UsageInfo` - the generic
  envelope every product Lambda reuses); `config/PlatformCatalogAwsProperties` (kept separate from
  F001/F002's frozen `PlatformAwsProperties`, now covers 3 table names).
- `services/mailchimp-service`: new `saas/` package (`CurrentMailchimpUser` ThreadLocal,
  `SaasMailchimpSecretProvider` `@Profile("saas") @Primary`, `EnvUsageLimitProvider` - fails fast,
  never invents a quota number); new `lambda/` package (`MailchimpLambdaContext` bootstrapping a
  non-web Spring context, `MailchimpExportLambdaHandler`/`MailchimpImportLambdaHandler`, DTOs,
  `MailchimpLambdaResponses`, `AuthorizerContext`); `pom.xml` (AWS Lambda Java deps, shade-plugin
  `-aws` classifier).
- `common/common-mailchimp/pom.xml`: test-jar execution exposing `StubMailchimpClient`/
  `FakeSecretProvider` to mailchimp-service's handler tests.
- `infra/platform-cdk/.../PlatformStack.java`: creates the `TokenAuthorizer` (backed by F002's
  `authorizerFn`, cache TTL=0) and attaches it to `/mailchimp/export` and `/mailchimp/import`; adds
  Entitlements, Usage, and Audit DynamoDB tables (6 total); 2 new Mailchimp Lambda functions (7
  total); scoped IAM grants including a pattern-scoped `secretsmanager:GetSecretValue` policy.
- `mcp/mailchimp-mcp/index.js`: `ALOAPP_MODE=local|saas` split - SaaS mode adds a Bearer auth
  header, routes to `/mailchimp/export`/`/mailchimp/import`, and never registers `ensure_api_running`.

### Architecture Implemented
- **Entitlement**: `EntitlementChecker.requireAccess` throws `EntitlementDeniedException` unless a
  DynamoDB-backed `Entitlement` record exists with `status == ACTIVE` (fail-closed: missing record
  = denied, same as inactive).
- **Usage**: `UsageChecker.checkAndIncrement` keys on `(userId, product, yyyy-MM)`, rejects before
  incrementing once `usedSoFar >= limit` (rejected calls don't count), flags a `USAGE_LIMIT_LOW`
  warning at <=10% of limit remaining. Atomicity verified with a 20-thread concurrent-increment IT.
- **Secret/credential resolution**: `SaasMailchimpSecretProvider` looks up the current thread's
  userId's `IntegrationMetadataRepository` record, filters `ACTIVE`, then resolves via
  `SecretStore` (Secrets Manager) - per-user, per-invocation, no caching, because
  `MailchimpCredentialsResolver`/`MailchimpHttpClient` already re-resolve credentials on every call
  with zero changes needed to either file.
- **Audit**: `AuditRepository.record(AuditRecord)` writes one immutable row per Lambda call
  (`userId`/`executionId`/`product`/`action`/`success`/`occurredAt`) to a dedicated DynamoDB table,
  for both success and failure outcomes (entitlement-denied and usage-exceeded failures are
  audited too, since userId is known before either check runs).
- **Response envelope**: every response carries `success`/`data or error`/`usage`/`warnings`/
  `executionId`; `MailchimpLambdaResponses.mapException` translates `EntitlementDeniedException`
  (403), `UsageLimitExceededException` (429), `SecretNotFoundException` (409),
  `MalformedRequestException` (400), and existing `ProspectAutomationException` subtypes to their
  proper HTTP status, never a raw stack trace.

### Tests and Build Results
- `common-platform`: 30 unit tests (incl. `EntitlementCheckerTest` x4, `UsageCheckerTest` x4) +
  10 DynamoDB Local IT tests (`DynamoDbEntitlementRepositoryIT` x4, `DynamoDbUsageCounterRepositoryIT`
  x4, `DynamoDbAuditRepositoryIT` x2, the latter added mid-session) - IT tests verified manually
  against a real `amazon/dynamodb-local` container (raw `docker run`, temporarily hardcoded
  `localhost:8000`, same Testcontainers/Docker-29.x workaround as F002 - see Session 7), then
  reverted to the portable `@Testcontainers`-based source before committing.
- `mailchimp-service`: 29 tests, all green, incl. `MailchimpLambdaContextTest` (the one test that
  boots the real `MailchimpLambdaContext.get()` path and resolves every bean the handlers need,
  including `AuditRepository`) and 2 new audit-specific assertions
  (`successfulCallWritesAnAuditRecord`, `deniedCallIsAlsoAuditedAsAFailure` per handler).
- `infra/platform-cdk`: 8 tests, all green - `createsExactlySixDynamoDbTablesOnDemandBilling`,
  `authorizerExistsWithCachingDisabled` (1 Authorizer, TOKEN, TTL=0),
  `bothMailchimpMethodsReferenceTheAuthorizerAndRequireCustomAuth` (2 Methods, `CUSTOM` auth type,
  real `AuthorizerId`), and the existing no-bare-wildcard IAM check (now covering the audit-table
  write grant too).
- Full reactor regression (`mvn test -fae`): every module `SUCCESS` except the pre-existing,
  unrelated `common-knowledge` JDK17-vs-21 compilation failure (confirmed via
  `grep -A 20 "Reactor Summary"` - the same sole failure as every prior run this session).

### Deviations From the Approved Plan
1. **Audit write was missed on first pass.** The response envelope (`success`/`data`/`usage`/
   `warnings`/`executionId`) was built, but subtask 11's "minimal DynamoDB audit write per call"
   was not - caught during this session's own completion review (by re-reading the F003 spec
   against `grep -ril audit` over the new code, which came back empty) before reporting F003 done.
   Fixed by adding `AuditRecord`/`AuditRepository`/`DynamoDbAuditRepository`/`AuditItem`, a sixth
   DynamoDB table (`aloapp-audit`, write-only IAM grant), and wiring both Lambda handlers to record
   every call (success and failure) in a `finally` block. Verified via a real DynamoDB Local IT and
   2 new handler-level unit tests before this session was reported complete.
2. **No actual SAM CLI local harness.** Subtask 13 ("Local test harness (SAM local / stubbed
   authorizer context)") was satisfied via direct `APIGatewayProxyRequestEvent`/`Context`
   construction in JUnit tests, the same approach F002 used to prove Authorizer accept/deny
   behavior - SAM CLI is not installed in this sandbox and was never strictly required to
   exercise the handler contract.
3. **Authorizer-attachment proof is structural, not a live call.** Subtask 14 asked for "an
   invalid access token cannot reach the Mailchimp Lambda" as an infra-level proof. What exists is
   a CDK `Template` assertion proving the `TokenAuthorizer` (TTL=0) is attached to exactly the 2
   Mailchimp Methods with `AuthorizationType: CUSTOM` - a synthesis-time structural guarantee, not
   a live API Gateway invocation. An actual live-call proof requires a real AWS deployment, which
   contradicts the acceptance criterion "round-trips locally without a live AWS account."
4. **mailchimp-mcp's automation tools and `check_configuration` remain LOCAL-only.** No SaaS
   Lambda backend exists for them (only export/import got Lambda handlers, per F003's explicit
   scope) - documented as an honest, intentional gap rather than silently stubbed or routed
   somewhere incorrect.
5. **`MAILCHIMP_MONTHLY_REQUEST_LIMIT` is deliberately never set.** The real monthly-quota number
   is an unresolved product/commercial decision. `EnvUsageLimitProvider` fails fast
   (`IllegalStateException`) rather than inventing a default, per this session's explicit
   instruction not to hardcode a business number.

### New Blockers Discovered
None blocking. The Testcontainers/Docker-29.x incompatibility (same as F002) was worked around
again for the new `DynamoDbAuditRepositoryIT`, using the identical manual-verification procedure.

### F003 Status: ✅ COMPLETE
Every completion criterion and acceptance criterion is satisfied, including the audit record this
session initially missed and then closed before reporting completion.

### Next Session
F004 (Gmail SaaS Rebuild) is next - explicitly not started in this session, per instruction.

---

## Session 9: F003 STATUS CORRECTION - 2026-09-12

### Summary
Documentation-only correction, requested before freezing F003: Session 8's completion report
correctly disclosed that the Authorizer-attachment proof (subtask 14) is a CDK Template-assertion,
not a live AWS call, and that `MAILCHIMP_MONTHLY_REQUEST_LIMIT` is intentionally unset - but it did
not yet record these as their own explicit, separately-tracked statuses, and no deferred task
existed yet for the real-AWS verification work. No production code changed in this session.

### Documentation Corrections Made
1. **Live Authorizer verification.** The CDK assertions (`authorizerExistsWithCachingDisabled`,
   `bothMailchimpMethodsReferenceTheAuthorizerAndRequireCustomAuth`) prove structurally that the
   Mailchimp routes use `CUSTOM` authorization, reference the real `TokenAuthorizer`, that the 4
   auth routes remain public, and that the Authorizer's cache TTL is zero. This is accepted as the
   F003 implementation-level proof. It is NOT a live deployed-AWS invocation proving an invalid
   token is rejected, a valid token reaches the Lambda, and userId propagates through a real
   Authorizer context - that has not been performed. Recorded explicitly in `epcc-features.json`
   (`F003._liveAwsVerificationStatus`, subtask 14's `_deviation`) and `EPCC_PLAN.md` §6. Added a
   new `deferred` entry: "F003 live AWS deployment verification" - not a blocker for F004.
2. **Mailchimp monthly request limit.** Confirmed `EnvUsageLimitProvider`'s fail-fast behavior is
   unchanged and correct - no default was ever invented, and none was added now. Recorded
   explicitly as `F003._mailchimpCommercialQuotaStatus: "PENDING PRODUCT DECISION"` in
   `epcc-features.json` and a new `deferred` entry, noting this does not invalidate the generic,
   already-complete `UsageChecker`/`UsageCounterRepository` implementation - only that a real
   deployment cannot process billable Mailchimp requests until a number is chosen and configured.

### Files Changed
`EPCC_PLAN.md` (§6 status block), `epcc-features.json` (F003 status fields, subtask 14's
`_deviation` text, two new `deferred` entries), `epcc-progress.md` (this entry). No source files
touched - production code was correct and unchanged.

### F003 Final Status
- **F003 CODE: COMPLETE / FROZEN**
- **F003 CDK/infrastructure wiring: COMPLETE**
- **F003 live AWS verification: PENDING** (deferred task added; not a blocker for F004)
- **Mailchimp commercial quota: PENDING PRODUCT DECISION** (deferred; does not invalidate the
  generic usage-checking implementation)

F001 and F002 were not reopened or modified.

### Next Session
F004 (Gmail SaaS Rebuild) may begin safely - explicitly not started in this session, per
instruction.

---
