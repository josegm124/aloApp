# platform-cdk

CDK (Java) app for the aloApp SaaS control plane: F002-F005 + Block C (Stripe billing) +
Meeting Knowledge Assistant V1. See `PlatformStack`'s javadoc for what each feature added, and
`PlatformStackTest` for the exact, currently-asserted resource counts (11 DynamoDB tables, 5
Secrets Manager secrets, 37 Lambda functions, 1 API Gateway REST API with a TOKEN Lambda
Authorizer, plus - as of Release Hardening §3.3 - 1 private S3 bucket + 1 CloudFront distribution
for `web/aloapp-web`'s DEV hosting, and an OpenSearch Serverless collection for Meeting). Don't
trust a resource count written in prose anywhere, including this file - `PlatformStackTest` is
enforced by `mvn test` and cannot silently drift the way a comment can.

Deliberately outside the root Maven reactor (its own `pom.xml`, own `mvn test`) - see that pom's
description. Not part of `mvn clean install` from the repo root.

## Status (current, 2026-09-17)

Everything below "Status (Stage 2...)" through Stage 4 is still accurate and unchanged. Since then,
still against the same live `AloAppPlatformStack`:

- **Block C (Stripe billing)** and **Meeting Knowledge Assistant V1** (`common-meeting`/
  `meeting-service` - the SaaS-native product, distinct from the older `knowledge-backend` demo)
  are both COMPLETE / FROZEN - see `EPCC_PLAN.md`'s Block C and Meeting Stage 1-3 sections.
- **Release Hardening** (audit `errorCode`/`durationMs`, the Stripe open-redirect fix, and
  `web/aloapp-web`'s own DEV deploy - this module's newest addition) is COMPLETE / FROZEN for
  the sections closed so far - see `EPCC_PLAN.md`'s Release Hardening section for exact status.
- **`web/aloapp-web` DEV hosting** (§3.3): private S3 bucket, readable only by CloudFront via
  Origin Access Control (never a public bucket policy), HTTPS-only, SPA fallback (403/404 →
  `index.html`/200). Live at the stack's `WebAppUrl` output - run
  `aws cloudformation describe-stacks --stack-name AloAppPlatformStack --profile aloapp-dev
  --region us-east-1 --query "Stacks[0].Outputs"` to read the current URL rather than trusting one
  written down here, since a bucket/distribution replacement would change it.
- Still open, unchanged from Stage 2/3/4: `aloapp/platform/google-oauth-client` remains a
  placeholder (real Google OAuth still not provisioned), and real-provider validation for every
  product is still deliberately deferred to production acceptance, not attempted here.

## Status (Stage 2, 2026-09-14) — STAGE_2_STATUS = COMPLETE / FROZEN

`AloAppPlatformStack` is **deployed and live**: `UPDATE_COMPLETE`, 18 Lambda functions, 7 DynamoDB
tables, 2 Secrets Manager secrets, 1 API Gateway REST API with a TOKEN authorizer, 19 IAM roles -
all read-only-verified against the account. Auth is verified end-to-end against the live API
(`POST /auth/register`, `POST /auth/login`: correct/incorrect password, JWT issuance, refresh-token
persistence, no sensitive-data leaks, clean CloudWatch logs). See `EPCC_PLAN.md` §16 for the full
closure record, including a real packaging bug (`ClassNotFoundException` from Spring-Boot-repackaged
`-aws.jar`s) found and fixed via this exact deployment - see "AWS Lambda packaging" below.

- **Target account:** `830814652644`
- **Target profile:** `aloapp-dev`
- **Target region:** `us-east-1` (the profile's persisted region was corrected from a stale
  `us-east-2` - see `~/.aws/config` on the machine that deploys; this is local CLI config, not
  something this repo can fix for every operator).
- **CDK bootstrap:** executed (`CDKToolkit` `CREATE_COMPLETE`, 11 resources).
- **Open, not a Stage 2 gap:** `aloapp/platform/google-oauth-client` is still CDK's placeholder - a
  real Google Cloud OAuth client hasn't been provisioned, so live Gmail E2E is blocked pending that
  (a Stage 3 dependency, not a Stage 2 blocker - already decided). No entitlements are seeded yet,
  so no user has real product access - also carried into Stage 3.

## AWS Lambda packaging — FIXED_AND_RUNTIME_VERIFIED (2026-09-14)

The first real deploy's auth E2E test found every invocation of `platform-service`'s Lambdas
failing with `ClassNotFoundException` (CloudWatch). Cause: `maven-shade-plugin` was declared after
`spring-boot-maven-plugin` in `platform-service`/`mailchimp-service`/`lusha-service`'s `pom.xml` -
both bind to the `package` phase, and Maven runs same-phase plugins in declaration order, so shade
merged the already Spring-Boot-repackaged jar (`BOOT-INF/classes/...`) instead of the plain
compiled classes, nesting every handler class where AWS Lambda's plain classloader can't see it.
`gmail-service` never had `spring-boot-maven-plugin` and was already correct.

Fixed by reordering the two plugin declarations in the three affected `pom.xml` files (shade now
runs first) - no logic, handler, or route changes. `LambdaAwsArtifactPackagingIT` (JUnit, runs via
`mvn verify`/Failsafe) was added to all four services as a permanent regression guard: it opens the
real `-aws.jar` and fails if anything lives under `BOOT-INF/` or an expected handler class is
missing from the jar root. The redeploy that followed, plus a real auth E2E re-run against the live
API, is the runtime confirmation this fix actually works - not just the IT passing locally.
- **CDK CLI version - CLOSED:** `aws-cdk-lib` (the Java library this module depends on,
  `pom.xml`'s `cdk.version`) is pinned to `2.199.0`. The separate `aws-cdk` **CLI** package does
  not share that numbering - `aws-cdk@2.199.0` does not exist on npm; the CLI's own version was
  already at `2.1017.0` around the date `aws-cdk-lib@2.199.0` was published, and is at `2.1141.x`
  now. Approved decision: keep `aws-cdk-lib` at `2.199.0` and use **AWS CDK CLI `2.1141.0`** for
  all infrastructure operations (bootstrap, deploy, synth via the CLI) - AWS documents that a newer
  CDK Toolkit is compatible with supported older `aws-cdk-lib` versions. Verified in practice:
  `npx aws-cdk@2.1141.0 synth` against this repo's `cdk.json` succeeds and produces the same
  template shape as the direct Maven invocation. Treat any earlier "aws-cdk 2.199.0" reference in
  planning docs as the resolved mistaken conflation of the library version with the CLI version.

## Prerequisites before any synth/bootstrap/deploy

Each Lambda's code asset is `Code.fromAsset(...)` pointing at a specific service's **shaded** jar
(Maven Shade `aws` classifier), not the plain jar `ensure_api_running` starts locally:

```bash
cd /path/to/aloApp
mvn -pl services/platform-service -am package
mvn -pl services/mailchimp-service -am package
mvn -pl services/gmail-service -am package
mvn -pl services/lusha-service -am package
mvn -pl services/meeting-service -am package
```

This produces `services/*/target/*-1.0.0-aws.jar`, which is what `PlatformStack`'s
`PLATFORM_LAMBDA_JAR_PATH`/`MAILCHIMP_LAMBDA_JAR_PATH`/`GMAIL_LAMBDA_JAR_PATH`/
`LUSHA_LAMBDA_JAR_PATH`/`MEETING_LAMBDA_JAR_PATH` constants read by relative path at synth time.
Synthesis fails if any is missing. Prefer `mvn clean install -DskipTests` over a bare `package` if
`target/` might already hold a build from an interrupted prior run - a stale `target/` directory
has caused real Maven Shade double-shading (jar size roughly doubling) for these modules before.

Also required for `web/aloapp-web`'s hosting (Release Hardening §3.3): a built `dist/` directory -
`cd web/aloapp-web && npm install && npm run build` - which `WEB_APP_DIST_PATH` (default
`../../web/aloapp-web/dist`, overridable via `-Dwebapp.dist=...`) reads at synth time. Synthesis
fails if it's missing too.

## `cdk.json`

```json
{
  "app": "mvn -e -q compile exec:java"
}
```

Minimal on purpose: no `context` feature-flag block was added, so synthesized output is unchanged
from what `PlatformStackTest` already asserts - adding the standard `cdk init`-generated feature
flags was considered and deliberately deferred, since several of them change synthesized resource
defaults (e.g. log retention, removal policies) and would need re-verifying every existing test
assertion, which is out of Stage 2's scope. `exec-maven-plugin` (added to this module's `pom.xml`
alongside `cdk.json`) points that command at `PlatformCdkApp.main`.

Verified locally (Stage 2): running the exact command `cdk.json` declares -
`mvn -e -q compile exec:java` - synthesizes `AloAppPlatformStack` successfully with no CDK CLI
installed and no AWS calls, producing a CloudFormation template with the expected 18 Lambdas, 7
tables, 2 secrets, 1 authorizer. This proves the CLI wiring is correct; it does not itself require
or exercise the `aws-cdk` npm package.

### Sandboxed dev-machine note

Java CDK's asset staging copies each Lambda jar into a `cdk.out`-style directory under the OS temp
directory. In this project's sandboxed dev environment, `/tmp` is a small quota-limited tmpfs and
that copy fails with `EDQUOT` (`Unknown system error -122`) for the larger service jars - unrelated
to any code in this module. Point `TMPDIR` at a directory on real disk before running `mvn test` or
`cdk synth` here if you hit that:

```bash
mkdir -p target/tmp
TMPDIR="$(pwd)/target/tmp" mvn test
```

This is a local-machine workaround, not a repo or CDK configuration change - a normal CI runner or
developer machine with an unconstrained `/tmp` should not need it.

## Bootstrap and deploy - already executed; commands recorded for the next redeploy

Both already run (user-authorized) and read-only-verified - `CDKToolkit` and `AloAppPlatformStack`
both exist and are healthy. Kept here for the next redeploy (e.g. after another code change):

```bash
# Read-only checks - safe to run any time:
aws sts get-caller-identity --profile aloapp-dev
aws configure get region --profile aloapp-dev
aws cloudformation describe-stacks --stack-name CDKToolkit --profile aloapp-dev --region us-east-1
aws cloudformation describe-stacks --stack-name AloAppPlatformStack --profile aloapp-dev --region us-east-1

# Already run once - re-running against an existing CDKToolkit is idempotent/a no-op:
npx aws-cdk@2.1141.0 bootstrap aws://830814652644/us-east-1 --profile aloapp-dev

# Redeploy after a code change - requires the five -aws.jar builds (and, if web/aloapp-web
# changed, its dist/ rebuild) above to be current.
# Review `cdk diff` first; a routine code-only redeploy should show only Code.S3Key changes - a
# fresh local `mvn clean install` of any service also causes this on every OTHER unchanged
# service's Lambda too (a known non-functional jar-timestamp issue inside Spring Boot's merged
# META-INF/spring.factories, not a real code difference - verified byte-identical against live
# multiple times; see EPCC_PLAN.md's Release Hardening §12 notes).
npx aws-cdk@2.1141.0 diff --profile aloapp-dev
npx aws-cdk@2.1141.0 deploy --profile aloapp-dev --outputs-file cdk-outputs.json
```

## Required manual configuration after a real deploy (not automated by this stack, by design)

These are documented gaps, not oversights - each is called out in `PlatformStack`'s own comments
as a deliberately-unset placeholder, so a fresh deploy never silently invents a business value.

**No longer on this list (2026-09-14):** `MAILCHIMP_MONTHLY_REQUEST_LIMIT` / `GMAIL_MONTHLY_REQUEST_LIMIT`
/ `LUSHA_MONTHLY_REQUEST_LIMIT` are wired directly into `PlatformStack.java` as IaC (500 / 2000 /
1000, per the closed usage-policy decision, `EPCC_PLAN.md` §11) - no manual post-deploy step needed
for these three; they deploy already set.

- `aloapp/platform/jwt-signing-key` secret: replace the CDK placeholder with a real base64,
  ≥256-bit value via `aws secretsmanager put-secret-value`.
- `aloapp/platform/google-oauth-client` secret: same, with the real Google Cloud OAuth client
  id/secret JSON.
- `aloapp/platform/stripe-api-key` secret (Block C): same pattern - a Stripe restricted key
  (`rk_test_...`/`rk_live_...`, never a full secret key - permissions: Customers, Checkout Sessions,
  Customer Portal, Subscriptions, all Write, nothing else) via `put-secret-value`.
- `aloapp/platform/stripe-webhook-signing-secret` secret (Block C): the `whsec_...` issued when the
  webhook endpoint is registered in the Stripe Dashboard/API pointing at this stack's
  `/billing/webhook` route, subscribed to exactly the event types `ProcessStripeWebhookUseCase`
  processes (`checkout.session.completed`, `checkout.session.async_payment_succeeded`,
  `customer.subscription.{created,updated,deleted}`, `invoice.paid`, `invoice.payment_failed`).
- `STRIPE_PRICE_MAILCHIMP`/`STRIPE_PRICE_LUSHA`/`STRIPE_PRICE_GMAIL`/`STRIPE_PRICE_MEETING`/
  `STRIPE_PRICE_FULL_BUNDLE` (Block C): real Stripe Price ids, not secrets - read from the
  CDK-invoker's own environment at `cdk deploy` time (see `PlatformStack.envOrEmpty`), never
  hardcoded. Must be exported before every `cdk synth`/`diff`/`deploy` or the billing Lambdas fall
  back to rejecting every product as `UNSUPPORTED_PRODUCT`. Not stored anywhere in AWS itself, but
  readable back (non-secret) from any already-deployed billing Lambda's own config: `aws lambda
  get-function-configuration --function-name <one of the 4 billing Lambdas>
  --query "Environment.Variables"`.
- `WEB_APP_ALLOWED_ORIGINS` (Release Hardening §2/§3.3): comma-separated http(s) origins
  `AllowedRedirectOrigins` accepts for Stripe checkout/portal `successUrl`/`cancelUrl`/`returnUrl`.
  Defaults to `http://localhost:5174` if unset - must include `web/aloapp-web`'s real deployed
  origin (the stack's `WebAppUrl` output, as `https://<domain>`, no trailing slash) once that
  exists, or every checkout/portal request from the deployed frontend gets rejected as
  `INVALID_REDIRECT_URL`. Same "export before every synth/diff/deploy" rule as the Stripe Price ids
  above - this fails closed (empty allowlist rejects everything), never open.
- `app.mailchimp.audience-defaults` (postal address, campaign defaults): only needed if the
  Mailchimp import flow must be able to create a brand-new audience; importing into an existing
  audience never reads it. Still deliberately unset - `CREATE_NEW_MAILCHIMP_AUDIENCE = DEFERRED`.
- Entitlements: Mailchimp/Lusha/Gmail have no seeding path yet - grant access by writing rows
  directly (see `EntitlementRepository`) until each has its own provisioning/billing flow. Block C's
  four billing products (`MAILCHIMP`/`LUSHA`/`GMAIL`/`MEETING`/`FULL_BUNDLE` via Stripe) are the
  exception: `ProcessStripeWebhookUseCase` syncs entitlements automatically from subscription state,
  no manual seeding needed once a user has a real Stripe subscription.

## Tests

```bash
mvn test
```

23 tests unit-verify the synthesized template (`Template.fromStack`, no live AWS, no CDK CLI
needed) - table/Lambda/route counts, the authorizer, that no IAM policy uses a bare `"*"` resource
(with two accepted, documented exceptions for CDK's own framework-internal custom resources - see
that test's javadoc), that only `StripeWebhookFunction` gets the webhook signing secret's env var
(a real bug this scoping caught - see `EPCC_PLAN.md` §19), and (Release Hardening §3.3) that
`web/aloapp-web`'s bucket is private/encrypted/auto-deleting and its CloudFront distribution uses
Origin Access Control (never a public bucket policy), redirects to HTTPS, and maps both 403 and
404 back to `index.html`/200 for SPA client-side routing.

## Deployment runbook (Release Hardening §13)

One consolidated procedure, DEV and PROD sections separated below - everything above this section
already covers each individual step in more depth; this just orders them into one repeatable
sequence. No secrets are embedded anywhere in this file or in this runbook.

### DEV (this is the environment that actually exists today)

1. **Prerequisites**: `JAVA_HOME` on a JDK 21 (see root `CLAUDE.md`), Node 22, `AWS_PROFILE=aloapp-dev`
   `AWS_REGION=us-east-1` (or your own DEV profile/region), `TMPDIR` pointed at a real-disk
   directory if you hit the sandboxed-dev-machine `/tmp` EDQUOT issue noted above.
2. **Build every Lambda jar** (see "Prerequisites before any synth/bootstrap/deploy" above) - all
   five `mvn -pl services/<x>-service -am package` (or `clean install -DskipTests` if `target/`
   might be stale) commands.
3. **Build the frontend**: `cd web/aloapp-web && npm install && npm run build` - required before
   any synth/diff/deploy that touches `WebAppDeployment` (i.e. essentially always, since it's part
   of the same stack).
4. **Export the non-secret runtime env vars** every synth/diff/deploy needs (`STRIPE_PRICE_*`,
   `WEB_APP_ALLOWED_ORIGINS`) - see "Required manual configuration" above for where to read the
   current live values back from if you don't have them handy (`aws lambda
   get-function-configuration` on any already-deployed billing Lambda).
5. **Run the test suites**: `mvn test` (from `infra/platform-cdk`) - all 23 must pass before
   touching AWS.
6. **Diff before applying anything, always**: `npx aws-cdk@2.1141.0 diff --profile aloapp-dev`
   (see "CDK CLI version" above for why the CLI version differs from `aws-cdk-lib`'s). Read every
   line - a routine code-only redeploy should show only `Code.S3Key` changes (see the
   reproducible-build note in `EPCC_PLAN.md`'s Release Hardening §12 for why even a genuinely
   unchanged Lambda can still show one such line) plus whatever you deliberately changed. Stop and
   investigate anything else, especially anything with `[-]`/replacement markers on a table,
   secret, or IAM statement.
7. **Deploy**: `npx aws-cdk@2.1141.0 deploy --profile aloapp-dev --outputs-file cdk-outputs.json`.
8. **Verify, read-only, every time** (never trust a deploy's own "success" output as the final
   word): `aws cloudformation describe-stacks --stack-name AloAppPlatformStack` shows
   `UPDATE_COMPLETE`; `aws cloudwatch describe-alarms` shows all four alarms in `OK` (Release
   Hardening §7); hit the `WebAppUrl` output over HTTPS and confirm it 200s; run at least one real
   auth smoke call (`POST /api/v1/auth/login` against a known DEV test credential, or the fuller
   sequence in the Auth/session hardening notes: register → login → refresh → logout, each
   response code checked).

**Rollback**: this stack has no separate "previous version" artifact to redeploy - CloudFormation
itself is the rollback mechanism. If a deploy's changeset is bad, either (a) it fails/rolls back
automatically (CloudFormation's own default behavior on a failed update - the stack returns to
`UPDATE_ROLLBACK_COMPLETE`, still serving the pre-deploy code, no action needed beyond
investigating why), or (b) it succeeds but the new code is behaviorally wrong - in that case, check
out the last-known-good commit, rebuild that commit's jars/frontend (steps 2-3 above), and
`cdk deploy` again; there is no faster "revert" path than a forward-fixing redeploy, by design (no
CD/auto-rollback pipeline exists - see `ci.yml`'s own comment on why).

### PROD (does not exist yet - nothing here has ever been executed)

Same procedure as DEV above, against a separate AWS account/profile/region, with these differences:

- A separate `cdk bootstrap` against the PROD account (never reuse DEV's `CDKToolkit`).
- Every placeholder secret (`jwt-signing-key`, `google-oauth-client`, `stripe-api-key`,
  `stripe-webhook-signing-secret`, `meeting-llm-api-key`) gets its own real PROD value via
  `put-secret-value` - never copied from DEV (a leaked DEV credential must never become a PROD
  credential too).
- `STRIPE_PRICE_*` point at PROD Stripe Price ids (`price_...` from Stripe **Live mode**, not Test
  mode) - see §14's production-config checklist for the full list of what's real-provider-gated.
- `WEB_APP_ALLOWED_ORIGINS` points at the real PROD frontend domain, never `localhost` or the DEV
  CloudFront domain.
- See §14 (`EPCC_PLAN.md`) for the full, never-yet-executed production-readiness checklist this
  runbook assumes is already satisfied before step 1 above ever runs against a PROD account.
