# platform-cdk

CDK (Java) app for F002-F005's AWS control plane: 7 DynamoDB tables, 2 Secrets Manager secrets,
18 Lambda functions, one API Gateway REST API with a TOKEN Lambda Authorizer. See
`PlatformStack`'s javadoc for what each feature added.

Deliberately outside the root Maven reactor (its own `pom.xml`, own `mvn test`) - see that pom's
description. Not part of `mvn clean install` from the repo root.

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
```

This produces `services/*/target/*-1.0.0-aws.jar`, which is what `PlatformStack`'s
`PLATFORM_LAMBDA_JAR_PATH`/`MAILCHIMP_LAMBDA_JAR_PATH`/`GMAIL_LAMBDA_JAR_PATH`/
`LUSHA_LAMBDA_JAR_PATH` constants read by relative path at synth time. Synthesis fails if any is
missing.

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

# Redeploy after a code change - requires the four -aws.jar builds above to be current.
# Review `cdk diff` first; a routine code-only redeploy should show only Code.S3Key changes.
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
- `app.mailchimp.audience-defaults` (postal address, campaign defaults): only needed if the
  Mailchimp import flow must be able to create a brand-new audience; importing into an existing
  audience never reads it. Still deliberately unset - `CREATE_NEW_MAILCHIMP_AUDIENCE = DEFERRED`.
- Entitlements: `aloapp-entitlements` has no seeding path yet - grant access by writing rows
  directly (see `EntitlementRepository`) until a real provisioning/billing flow exists.

## Tests

```bash
mvn test
```

9 tests unit-verify the synthesized template (`Template.fromStack`, no live AWS, no CDK CLI
needed) - table/Lambda/route counts, the authorizer, and that no IAM policy uses a bare `"*"`
resource.
