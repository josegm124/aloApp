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

## ⚠️ Status (current, 2026-10-16): NOTHING IS DEPLOYED - full AWS teardown

Every status block below this one describes infrastructure that **no longer exists**. On
2026-10-16 the owner tore down the whole platform to stop spend (budget alerts; no real customers,
Stripe never had live subscribers). In account `830814652644` (profile `aloapp-dev`, us-east-1):

- Deleted: `AloAppPlatformStack` (DEV) and `AloAppPlatformProdStack` (PROD) - every Lambda, API
  Gateway, CloudFront distribution, OpenSearch Serverless collection and Lambda layer with them.
- Deleted by hand afterwards (they were `RemovalPolicy.RETAIN`, so stack deletion left them): all
  22 DynamoDB tables (`aloapp-*`, `aloapp-prod-*`), the 3 `MeetingDocumentsBucket` S3 buckets,
  the 50 `/aws/lambda/AloAppPlatform*` log groups, the 3 `PlatformApiCloudWatchRole` IAM roles.
- Secrets: the 10 stack-managed secrets went with the stacks; `aloapp/dev/e2e-user` and
  `aloapp/users/<id>/mailchimp` were scheduled for deletion (7-day recovery window).
- **Kept on purpose:** `CDKToolkit` (bootstrap stack - near-zero cost, so a redeploy needs no new
  `cdk bootstrap`). Verify with `aws cloudformation list-stacks --profile aloapp-dev`.
- **All data is gone** (users, subscriptions, usage, audit, Meeting documents). Not recoverable.

### To bring it back

The runbooks below ("Deployment runbook", DEV and PROD) are still the correct procedure - treat
every redeploy as a **first deploy**:

1. Build the `-aws.jar`s + frontend, export the env vars, `cdk diff` (expect only `[+]`), `cdk
   deploy` - exactly as in the DEV/PROD runbooks.
2. Every secret value must be re-entered with `put-secret-value` after the first deploy (names in
   "Secrets bootstrap plan" and "Required manual configuration after a real deploy"): JWT signing
   key, Google OAuth client, Stripe restricted key, Stripe webhook signing secret, Anthropic key.
   No values were kept anywhere - get them again from each provider.
3. API Gateway and CloudFront URLs will be **new**. Update everything that pointed at the old
   ones: the Stripe webhook endpoint (Stripe Dashboard - the old registration now points at a
   dead URL and should be deleted), Google OAuth redirect URIs, `WEB_APP_ALLOWED_ORIGINS`.
   `cdk-outputs-prod.json`, if present locally, holds the old dead URLs - ignore it.
4. `STRIPE_PRICE_*` ids can no longer be read back from a deployed Lambda - take them from the
   Stripe Dashboard (Products).
5. Meeting starts with an empty index - re-ingest documents.

## Status (2026-09-17) - superseded, infrastructure since destroyed (see above)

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

**Closed decision (updated mid-prep, 2026-09-18):** an earlier draft of this section said "a
separate AWS account" - that was revised. `dev` and `prod` deploy into the **same** AWS account/
region/profile (`830814652644`/`us-east-1`/`aloapp-dev`) as two fully independent CloudFormation
stacks, isolated by resource naming, not an account boundary - see `PlatformStack`'s own top-of-
class javadoc for exactly how (`envName`/`envSecretName`, `-c environment=prod` context).

#### Preparation closure status (2026-09-18, re-verified)

```
PROD_SYNTH_STATUS = PASS
PROD_DIFF_STATUS = PASS
DEV_CONTEXT_COMPATIBILITY = PASS
DEV_INFRA_DIFF_STATUS = CHANGES_PENDING_AUTHORIZATION
PROD_DEPLOY_STATUS = NOT_AUTHORIZED
DEV_DEPLOY_STATUS = NOT_AUTHORIZED
```

- **`PROD_SYNTH_STATUS = PASS`**: `cdk synth -c environment=prod` succeeds, produces exactly
  `AloAppPlatformProdStack.template.json` (never `AloAppPlatformStack`).
- **`PROD_DIFF_STATUS = PASS`**: `cdk diff -c environment=prod` against the real, live AWS account
  shows the new `AloAppPlatformProdStack` as 363 pure `[+]` (create) lines - zero `[~]`
  (modify), zero `[-]` (delete/replace). A first deploy would create only new resources; nothing
  DEV owns is referenced, read, or altered.
- **`DEV_CONTEXT_COMPATIBILITY = PASS`**: the default context (no `-c environment` flag, exactly
  what every prior `cdk synth`/`diff`/`deploy` this project has ever run) still resolves to
  `AloAppPlatformStack` - confirmed via a fresh synth producing exactly that template - and every
  physical resource name under it (`envName`/`envSecretName` with `environment="dev"`) is
  byte-for-byte what it was before this preparation began. Locked in by 27 pre-existing
  `PlatformStackTest` cases that still assert the exact same literal names, unmodified.
- **`DEV_INFRA_DIFF_STATUS = CHANGES_PENDING_AUTHORIZATION`** (not `PASS`, not `FAIL` - a real,
  reviewed, deliberately-not-yet-applied change): `cdk diff` with the default (dev) context is
  **not** empty. Two, and only two, real (non-noise) resource-level changes:
  - `[-] AWS::CloudWatch::Alarm LambdaErrorsAlarm` and `[-] ... LambdaThrottlesAlarm` (destroy)
  - `[+]` 8 new alarms: `LambdaErrorsAlarm1..4` and `LambdaThrottlesAlarm1..4` (create)

  **Why this exists**: CloudWatch hard-rejects a Math Expression alarm referencing more than 10
  individual metrics (a real `ValidationError`, confirmed live, not assumed). Once `dev` and
  `prod` share one AWS account, the *previous* design (one bare account-wide, no-`FunctionName`-
  dimension Errors/Throttles metric per environment) would have silently summed **both**
  environments' Lambda errors into a single number - `prod`'s own bug could trip `dev`'s alarm and
  vice versa. The fix (environment-scoped Math Expression alarms, each naming only *this* stack's
  own 34 functions by `FunctionName`, chunked into groups of ≤10 to stay under the API limit)
  necessarily replaces `dev`'s existing 2 alarms with 8 more precisely-scoped ones - `dev` had
  exactly the same latent cross-contamination risk `prod`'s own alarms needed fixing for, so the
  correct fix touches both. **This is intentional and correct, not an accidental side effect of
  PROD prep - and it is explicitly not authorized for deploy in this pass.** Everything else in a
  default-context `cdk diff` is the already-documented, pre-existing, non-functional jar-timestamp
  noise (§12 - `Code.S3Key` changes and their corresponding `Lambda::Version`/`Alias` churn on
  every function, caused by rebuilding jars locally during this session, not by anything in this
  preparation) - zero new tables, zero IAM changes, zero secret changes, zero other resources
  touched.
- **`PROD_DEPLOY_STATUS = NOT_AUTHORIZED`** / **`DEV_DEPLOY_STATUS = NOT_AUTHORIZED`**: no
  `cdk deploy` has been run for either stack. See "Proposed deploy commands" below for exactly
  what would be run for each, once authorized - not executed here.

#### PROD config matrix

Every environment-specific value, where it comes from in each environment, and whether it's
secret. **No secret value is ever written below - only where it lives and how it's set.**

| CONFIG_KEY | DEV_VALUE_SOURCE | PROD_VALUE_SOURCE | SECRET? | REQUIRED_BEFORE_DEPLOY? |
|---|---|---|---|---|
| AWS account | `830814652644` (profile `aloapp-dev`) | **same** `830814652644`, same profile | No | Already exists |
| AWS region | `us-east-1` | `us-east-1` (same, by decision) | No | Already exists |
| CDK stack id | `AloAppPlatformStack` (default, no `-c environment`) | `AloAppPlatformProdStack` (`-c environment=prod`) | No | Yes - CDK context flag |
| DynamoDB table names | `aloapp-<x>` (unchanged, literal) | `aloapp-prod-<x>` (`PlatformStack.envName`) | No | Automatic - no action needed |
| Secrets Manager secret names | `aloapp/platform/<x>` | `aloapp/prod/platform/<x>` (`PlatformStack.envSecretName`) | Names: No. Values: Yes | Automatic naming; **values** required before real traffic |
| OpenSearch collection/policy names | `aloapp-meeting*` | `aloapp-prod-meeting*` | No | Automatic |
| API Gateway name | `aloapp-platform-api` | `aloapp-prod-platform-api` | No | Automatic |
| CloudWatch alarm names | `aloapp-lambda-errors-N`/etc. | `aloapp-prod-lambda-errors-N`/etc. | No | Automatic |
| S3/CloudFront physical names | CloudFormation-auto-generated, includes stack name | Same mechanism, different stack name -> different name automatically | No | Automatic |
| `jwt-signing-key` secret **value** | Set via `put-secret-value` (Stage 1/2) | Its own independent real value, **never** copied from DEV | Yes | Yes - §3 below |
| `google-oauth-client` secret **value** | DEV Google Cloud OAuth client id/secret | Separate PROD Google Cloud OAuth client id/secret (own project or own OAuth client) | Yes | Yes - §5 below |
| `stripe-api-key` secret **value** | Stripe **Test mode** restricted key | Stripe **Live mode** restricted key | Yes | Yes - §4 below |
| `stripe-webhook-signing-secret` **value** | Test-mode webhook's `whsec_...` | Live-mode webhook's own `whsec_...` (a different value even for the same endpoint URL) | Yes | Yes - §4 below |
| `meeting-llm-api-key` secret **value** | Still the original CDK placeholder (never a real key) | A real Anthropic key | Yes | Yes - §6 below |
| `STRIPE_PRICE_MAILCHIMP`/`LUSHA`/`GMAIL`/`MEETING`/`FULL_BUNDLE` | Test-mode Price ids, exported in the deployer's shell before every synth/diff/deploy | Live-mode Price ids, same export mechanism, different shell session/values | No (Price ids aren't secret) | Yes - every synth/diff/deploy |
| `WEB_APP_ALLOWED_ORIGINS` | `http://localhost:5174,https://d3q9t1y1x7sqij.cloudfront.net` | The PROD CloudFront domain (known only after the first PROD frontend deploy - see runbook step G) | No | Yes - every synth/diff/deploy touching billing Lambdas |
| Frontend API base URL (`VITE_API_BASE_URL`) | Defaults in-code to the live DEV API Gateway URL | Must be overridden at PROD frontend build time to the PROD API Gateway URL | No | Yes - PROD frontend build (step G) |
| Mailchimp/Lusha per-user provider secrets (`aloapp/users/<userId>/...`) | Written at runtime via each product's own setup-link/connect flow | Same mechanism, same naming - already environment-safe by construction (a PROD `userId` never collides with a DEV one, different Users table entirely) | Yes (per-user) | No code change needed - already correct |

#### Secrets bootstrap plan (§3) - exact names, never values

The user creates/sets these via `aws secretsmanager put-secret-value` (or Console) once real PROD
credentials exist. **This session never reads, requests, or sets any of these values** - only the
exact expected names are documented here, matching `PlatformStack.envSecretName`'s own output:

```
aloapp/prod/platform/jwt-signing-key
aloapp/prod/platform/google-oauth-client
aloapp/prod/platform/stripe-api-key
aloapp/prod/platform/stripe-webhook-signing-secret
aloapp/prod/platform/meeting-llm-api-key
```

None of these reuse a DEV secret name or value. Per-user provider secrets
(`aloapp/users/<userId>/mailchimp`, `.../gmail/<email>`, etc.) need no bootstrap step - they're
created automatically by each product's own connect/setup flow the first time a real PROD user
connects a real provider account, using the exact same code path DEV already uses (no PROD-specific
per-user secret naming was introduced - the `userId` itself already provides the isolation, since
PROD's Users table is entirely separate from DEV's).

To create a placeholder-holding secret before its real value is known (matching how every one of
these secrets already exists in DEV), `cdk deploy` itself creates each `Secret` construct with a
CDK-generated placeholder - no separate bootstrap command is needed for secret *creation*, only for
setting the *real value* once available:

```bash
# Run once per secret, only once its real value is ready - never with a placeholder/fake value:
aws secretsmanager put-secret-value --secret-id aloapp/prod/platform/jwt-signing-key --secret-string '<value never typed in chat or committed>'
```

#### Production deployment runbook (§8) - executable order

Every command below is safe to read; **none has been run against a PROD account** (none exists
yet). Steps A-C are prerequisites only this session's operator can complete (real accounts/
credentials); D onward are the same mechanical steps already proven working for DEV, just with
`-c environment=prod`.

```bash
# A. Nothing to create - PROD uses the SAME AWS account/profile as DEV (closed decision).
#    Confirm the profile still resolves to the right account before proceeding:
aws sts get-caller-identity --profile aloapp-dev   # expect Account: 830814652644

# B. Bootstrap CDK for PROD - actually a no-op: the account is already bootstrapped (same account
#    as DEV, one CDKToolkit serves both stacks). Read-only check, not a mutation:
aws cloudformation describe-stacks --stack-name CDKToolkit --profile aloapp-dev --region us-east-1

# C. Configure secrets - see the Secrets bootstrap plan above. Do this AFTER step F's first deploy
#    (the Secret constructs must exist before put-secret-value can target them), using each
#    provider's own real value once ready (§3-§7 below for exactly what's needed from where).

# D. Build every Lambda jar + the frontend (identical to DEV - see the DEV section above).

# E. Export PROD's own env vars (never DEV's) before every synth/diff/deploy:
export AWS_PROFILE=aloapp-dev AWS_REGION=us-east-1
export STRIPE_PRICE_MAILCHIMP=<PROD Live-mode Price id>
export STRIPE_PRICE_LUSHA=<PROD Live-mode Price id>
export STRIPE_PRICE_GMAIL=<PROD Live-mode Price id>
export STRIPE_PRICE_MEETING=<PROD Live-mode Price id>
export STRIPE_PRICE_FULL_BUNDLE=<PROD Live-mode Price id>
export WEB_APP_ALLOWED_ORIGINS=<PROD CloudFront domain, once known from step G's first run>

# F. Test, synth, diff, deploy the backend - -c environment=prod on every command:
mvn test    # from infra/platform-cdk
npx aws-cdk@2.1141.0 synth --app "mvn -e -q compile exec:java" -c environment=prod
npx aws-cdk@2.1141.0 diff --app "mvn -e -q compile exec:java" -c environment=prod
# Read every line. Expect ONLY [+] creates for a first deploy - any [~]/[-] on anything whose name
# does NOT start with "AloAppPlatformProdStack"/"aloapp-prod-" means something is wrong; stop.
npx aws-cdk@2.1141.0 deploy --app "mvn -e -q compile exec:java" -c environment=prod --outputs-file cdk-outputs-prod.json

# G. Deploy the frontend - already part of the same stack/deploy above (WebAppDeployment), but the
#    PROD CloudFront domain is only known AFTER this first deploy completes - read it back:
aws cloudformation describe-stacks --stack-name AloAppPlatformProdStack --profile aloapp-dev --region us-east-1 --query "Stacks[0].Outputs"
# Then re-export WEB_APP_ALLOWED_ORIGINS (step E) with that real domain and redeploy (step F) so
# checkout/portal redirects from the real PROD frontend aren't rejected.

# H. Configure the Stripe LIVE webhook (§14.1):
#    1. Stripe Dashboard -> Developers -> Webhooks -> Add endpoint (LIVE mode toggle on).
#    2. Endpoint URL: https://<PROD API Gateway domain from step G>/prod/billing/webhook
#    3. Select exactly these 7 events (matches ProcessStripeWebhookUseCase - no more, no fewer):
#       checkout.session.completed, checkout.session.async_payment_succeeded,
#       customer.subscription.created, customer.subscription.updated,
#       customer.subscription.deleted, invoice.paid, invoice.payment_failed
#    4. Stripe issues a whsec_... signing secret for THIS endpoint registration - store it:
aws secretsmanager put-secret-value --secret-id aloapp/prod/platform/stripe-webhook-signing-secret --secret-string '<never typed in chat or committed>'
#    5. Also store the LIVE restricted API key (rk_live_..., Customers/Checkout/Portal/
#       Subscriptions - Write, nothing else) the same way, into aloapp/prod/platform/stripe-api-key.
#    6. Create the 5 LIVE Products/Prices in the Stripe Dashboard (§14.1's exact list/amounts),
#       then export their real price_... ids as STRIPE_PRICE_* (step E) before the next deploy.

# I. Provider setup - each of these is a real external account/credential step only the user can
#    do; this session prepared exactly where each plugs in (§14.2-§14.4), created nothing:
#    - Google Cloud OAuth PROD client (own project or a second client in the existing one) ->
#      aloapp/prod/platform/google-oauth-client (JSON: {clientId, clientSecret}). Redirect URI is
#      https://<PROD API Gateway domain>/prod/gmail/oauth/callback (known only after step F/G).
#      Budget real time for Google's own app-verification review if using sensitive scopes.
#    - Real Anthropic API key -> aloapp/prod/platform/meeting-llm-api-key. Model stays Claude
#      Haiku 4.5 - no provider/model change during acceptance.
#    - One real (non-sensitive) Mailchimp account + one real Lusha account with credits, for
#      controlled acceptance testing only - connected later via the existing get_setup_link flow,
#      no platform-wide credential needed for either.

# J. Production acceptance - only after every prerequisite above (B-I) is real and confirmed. The
#    full sequence (not re-derived here - see the original mega-directive's own §2-§16 for the
#    exact per-product/per-failure-mode checklist this refers to):
#    1. Stripe LIVE: one minimal controlled real transaction (amount/product agreed with the user
#       beforehand, never multiple real charges) - checkout, webhook, entitlement activation,
#       portal, cancellation.
#    2. Real provider acceptance: Mailchimp, Lusha (spends real credits - minimal, controlled),
#       Gmail (dedicated test inbox), Meeting/Anthropic (real LLM smoke + cross-tenant isolation).
#    3. Full production E2E: one production-acceptance user, register -> purchase -> entitlement
#       -> MCP invocation -> usage increment -> portal -> logout/re-login -> cancellation.
#    4. Failure-path acceptance: invalid/expired JWT, entitlement denial, provider 4xx/5xx,
#       quota exceeded, duplicate webhook - structured errors, no leakage, no false audit success.
#    5. Observability/security/cost review against the LIVE PROD stack specifically (not assumed
#       from DEV's own already-passed review) - real alarms in OK state, real IAM/S3/secrets
#       review, real AWS Budget/cost check.
#    6. Acceptance-test data cleanup (classify KEEP/DELETE/REQUIRED_FOR_PROD, same discipline as
#       §11's DEV cleanup - never delete evidence required for support/audit).
#    7. Final regression + final documentation sync + final status block, matching this session's
#       own closure pattern for Release Hardening.

# K. Rollback - prepared, never exercised (no incident was provoked to test it):
#    - CloudFormation's own automatic rollback is the primary mechanism: a FAILED update reverts
#      the stack to its prior state on its own (UPDATE_ROLLBACK_COMPLETE) - no action needed
#      beyond investigating why it failed. Confirm with:
aws cloudformation describe-stacks --stack-name AloAppPlatformProdStack --profile aloapp-dev --region us-east-1 --query "Stacks[0].StackStatus"
#    - A deploy that SUCCEEDS but is behaviorally wrong has no faster path than a forward-fixing
#      redeploy from the last known-good commit (rebuild that commit's jars/frontend - steps D, F)
#      - there is no separate "previous Lambda version" rollback command, by design (no CD/auto-
#        rollback pipeline exists anywhere in this project - see ci.yml's own comment on why).
#    - Secret rotation procedure: put-secret-value with the new value, same secret name/ARN - every
#      Lambda re-resolves the secret at cold start (no code redeploy needed for a pure rotation).
#    - Stripe webhook rollback: re-point or delete the LIVE endpoint registration in the Stripe
#      Dashboard directly - not a CDK-managed resource, no cdk deploy involved either way.
#    - DynamoDB recovery: PAY_PER_REQUEST tables default to point-in-time recovery being available
#      to enable (not yet enabled by this stack for either environment - a real, documented gap,
#      not silently assumed present); every table's RemovalPolicy is RETAIN except the two
#      deliberately-ephemeral ones (handoff bucket, setup-sessions/OAuth-state TTL tables) - a
#      stack deletion never destroys user data by accident.
#    - Meeting re-index strategy: original documents are retained in S3 (RemovalPolicy.RETAIN);
#      OpenSearch Serverless itself has no built-in backup, so recovery from an index-level
#      problem means re-running ingestion from the retained S3 originals, not a point-in-time
#      restore - a real, documented limitation of the current design, not a gap introduced here.
#    - Scoped to AloAppPlatformProdStack only in every case above - none of this ever touches
#      AloAppPlatformStack (dev), and vice versa.
```
