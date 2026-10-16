# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## ⚠️ Current state (2026-10-16): nothing is deployed to AWS

The whole AWS platform (DEV and PROD stacks plus all retained tables/buckets/logs/secrets) was torn
down on 2026-10-16 to stop spend. Any doc in this repo that says something is "live" or "deployed"
predates that. Only the `CDKToolkit` bootstrap stack remains. All data is gone. Before assuming
anything exists in AWS, check it; to redeploy, start at `infra/platform-cdk/README.md` →
"Status (current, 2026-10-16)" → "To bring it back".

## What this repo is

Four independent product domains sharing one Git repo and one Maven reactor, each with its own MCP
adapter. No domain has a compile-time or runtime dependency on another — that isolation is the one
rule that must never be broken. If you're working on one domain, the other three are irrelevant and
must stay unaffected.

| Domain | Stack | Lives in | Talk to it via |
|---|---|---|---|
| **Mailchimp** | Java 17 / Spring Boot | `common/common-mailchimp`, `services/mailchimp-service`, `mcp/mailchimp-mcp` | REST on `:8080`, or `mailchimp-mcp` over stdio |
| **Lusha** | Java 17 / Spring Boot | `common/common-lusha`, `services/lusha-service`, `mcp/lusha-mcp` | REST on `:8081`, or `lusha-mcp` over stdio |
| **Meeting Knowledge Assistant** | Java 21 + Python + Node/React | `common/common-knowledge`, `services/knowledge-backend`, `services/knowledge-retrieval-service`, `services/embedding-service`, `mcp/knowledge-mcp`, `web/knowledge-web-app` | Web UI, REST, or `knowledge-mcp` over stdio |
| **email-mcp** | Python | `mcp/email-mcp` | `email-mcp` over stdio only — no REST, no UI, no paired backend |

`README.md` is the full orientation doc (§1-12) and is kept current — read it for anything not
covered here. Each component directory also has its own README with domain-specific detail.

## The aloApp SaaS platform (added on top of the four domains above)

The four domains above describe this repo's **original** shape: local-only tools, no auth, no
multi-tenancy. A SaaS control plane was added later, without touching that isolation rule — it's
not a fifth domain that talks to the other four, it's an opt-in shared layer each domain's
*service* (not its `common-*` module) can be composed with for a real multi-tenant AWS deployment.

- **`common-platform`** — auth (JWT issuance/refresh), Stripe billing, per-product entitlements,
  usage/quota counters, audit records, DynamoDB/Secrets Manager/S3 adapters. Provider-agnostic:
  knows nothing about Mailchimp/Lusha/Gmail/Meeting. Depended on by `services/*-service` (their
  Lambda handlers compose it with their own `common-*` module), **never** by a `common-*` module
  itself — `common-mailchimp` still depends only on `common-core`, exactly as stated above. Adding
  this dependency at the service layer is what makes each product's Lambda handlers multi-tenant
  and billable; it is not a violation of "no domain depends on another."
- **`services/platform-service`** — the Lambdas for auth, Stripe checkout/portal/webhook, and
  cross-product subscription status. Same `com.cead`/`1.0.0` reactor lineage as
  mailchimp-service/lusha-service (Java 17), unlike the knowledge-* modules.
- **`infra/platform-cdk`** — the CDK (Java) app that deploys ALL FIVE SaaS products
  (Mailchimp/Lusha/Gmail/Meeting Lambdas + platform-service's auth/billing Lambdas) plus
  `web/aloapp-web`'s hosting as one CloudFormation stack (`AloAppPlatformStack`, live in AWS
  account `830814652644`/`us-east-1`, profile `aloapp-dev`). Deliberately **outside** the root
  Maven reactor — own `pom.xml`, own `mvn test`, not part of `mvn clean install` from the repo
  root. See `infra/platform-cdk/README.md` for current live resource counts/status.
- **`web/aloapp-web`** — the SaaS product's own React/Vite frontend (login/register, plan +
  entitlements, Stripe checkout/portal redirects, Meeting document upload). A **different, newer**
  app from `web/knowledge-web-app` (§11 below) — that one stays untouched.
- **Gmail is a fifth product domain**, same shape as Mailchimp/Lusha: `common/common-gmail`,
  `services/gmail-service`, `mcp/gmail-mcp`. It only exists in the SaaS deployment (no local-only
  REST mode) since Gmail OAuth requires the platform's own callback/token-refresh machinery.
- **`common-meeting`/`services/meeting-service` is the SaaS-native "Meeting Knowledge Assistant"
  product** — multi-tenant, entitlement/usage-gated, OpenSearch **Serverless** (AOSS)-backed, its
  own DynamoDB document-metadata table, reuses `services/embedding-service`'s Docker image as its
  embedding sidecar (the one concrete link to the domain below). **This is a different, newer
  implementation from `common-knowledge`/`knowledge-backend`/`knowledge-retrieval-service`/
  `knowledge-web-app` (§11 below), not a rename or a replacement** — that stack stays exactly what
  §11 describes: a single-tenant, no-auth demo over one fixed OpenSearch-on-Docker instance, kept
  running and untouched. Never assume a "knowledge" reference and a "meeting" reference are the
  same code — check which module before changing either.
- **GCP Terraform Infrastructure Gate is a sixth product domain**, added 2026-09-18 as one of the
  two final new V1 products before the freeze: `common/common-gcp-terraform`,
  `services/gcp-terraform-service`, `mcp/gcp-terraform-mcp`. Stateless and deterministic — no
  provider credentials (it never calls GCP), no local mode, same "SaaS-only" shape as Gmail. A
  small, editable JSON catalog (`common-gcp-terraform/src/main/resources/gcp-services-catalog.json`)
  backs two backend-authoritative checks (completeness of a request, structural validity of
  generated Terraform) that a calling LLM uses as a gate — the LLM does the actual Terraform
  authoring, this product never generates or stores Terraform itself. Standalone paid product,
  deliberately **not** part of FULL_BUNDLE — see `StripeProductCatalog`'s class javadoc for why
  `INDIVIDUAL_PRODUCTS` and `BUNDLE_PRODUCTS` are now two different sets. See
  `common/common-gcp-terraform/README.md` and `mcp/gcp-terraform-mcp/README.md` for full detail.
- **Creative Direction / Visual Prompt Gate is a seventh product domain**, added 2026-09-18 as the
  second and last of the two final new V1 products before the freeze:
  `common/common-creative-direction`, `services/creative-direction-service`,
  `mcp/creative-direction-mcp`. Stateless and deterministic — no provider credentials, no image
  generation of any kind, no local mode, same "SaaS-only" shape as GCP Terraform/Gmail. A small,
  editable JSON catalog (`common-creative-direction/src/main/resources/creative-sectors-catalog.json`)
  of abstract, general design principles per sector (`CYBERSECURITY`/`HEALTH`/`ART_CULTURE`) backs
  its one tool, `get_creative_framework` — the calling LLM does the actual creative brief/image
  generation, this product never creates or stores an image, prompt, or brief. Two hard rules:
  explicit user choices always win over catalog suggestions, and a brand named in the user's content
  is never treated as a visual-identity instruction. Standalone paid product, deliberately **not**
  part of FULL_BUNDLE, same `StripeProductCatalog` split as GCP Terraform. See
  `common/common-creative-direction/README.md` and `mcp/creative-direction-mcp/README.md` for full
  detail.
- **MCP over the platform**: `mcp/mailchimp-mcp`, `mcp/lusha-mcp`, and `mcp/knowledge-mcp` each
  support an `ALOAPP_MODE=local|saas` env var — `local` (the default) talks to their own paired
  local REST service exactly as §1-12 describes, `saas` talks to the deployed SaaS Lambda API
  instead (for `knowledge-mcp`, `saas` mode is a **completely different product** underneath —
  Meeting V1, not `knowledge-retrieval-service` — see the note below). `mcp/gmail-mcp`,
  `mcp/gcp-terraform-mcp`, and `mcp/creative-direction-mcp` have no `local` mode at all, consistent
  with each only existing as a SaaS product. See `mcp/shared/README.md` for the shared session/auth
  mechanism every adapter uses in
  `saas` mode.
- Full status, resource counts, and stage-closure history: `README.md`'s top banner,
  `infra/platform-cdk/README.md`, and `EPCC_PLAN.md`/`epcc-progress.md` — don't duplicate or
  re-derive that history here, and don't rewrite it; append/correct going forward instead.

## Cross-domain gotchas

- **Two JDKs, one reactor.** Mailchimp/Lusha target Java 17; the knowledge-* modules require Java
  21. `JAVA_HOME` must point at a JDK 21 to build the whole reactor — it still emits correct Java
  17 bytecode for the other modules. A JDK 17 `JAVA_HOME` fails the knowledge-* modules with
  `class file version 65.0 ... only recognizes ... 61.0`, not an obvious version-mismatch message.
- **Port collision by default.** `mailchimp-service`/`knowledge-backend` both default to `:8080`;
  `lusha-service`/`knowledge-retrieval-service` both default to `:8081`. Fine individually; running
  one from each pair at once needs `BACKEND_PORT`/`MCP_PORT` env vars set on one side (see README
  §11).
- **Three unrelated secrets strategies, on purpose**: macOS Keychain (Mailchimp/Lusha), plain env
  vars (knowledge domain — `LLM_API_KEY`, `OPENSEARCH_PASSWORD`, see `.env.example`), GNOME
  Keyring (email-mcp, Linux-only). Never store secrets in source, `application.yml`, git, logs, or
  HTTP responses. Don't try to unify these — the domains don't share a deployment target.
- **The knowledge-* Maven modules have their own parent POM lineage** (`spring-boot-starter-parent`
  directly, groupId `com.meetingknowledge`, version `0.1.0-SNAPSHOT`) — not this repo's root
  `alo-app` pom/groupId `com.cead`/version `1.0.0`. They're aggregated into the root reactor for
  build convenience only.
- **The Lusha→Mailchimp chained flow no longer exists as one call.** There is no
  `POST /api/v1/workflows/lusha-to-mailchimp` endpoint anymore. The equivalent is two MCP calls —
  `lusha_search_prospects` writes an xlsx file, then `import_contacts_from_file` reads it — see
  README §8. Do not reintroduce a direct Lusha→Mailchimp code dependency to "simplify" this.
- **Folding in a new domain**: restructure it in its own repo first into single-responsibility
  pieces mirroring this layout, verify there, then copy in (never move — the source stays
  independently versioned). After copying, verify: `mvn dependency:tree` shows zero cross-domain
  references either way, any MCP adapter exposes only its own tools to a real MCP client, and no
  secret/token/credential file rode along in the copy.

## Build & test commands

From the repo root (needs `JAVA_HOME` on a JDK 21 for the knowledge-* modules to compile; produces
correct Java 17 bytecode for every other module either way):

```bash
mvn clean install                              # all 14 Java modules, build + test
mvn test                                        # all module test suites, no live infra needed
mvn -pl services/mailchimp-service -am install  # one service + its actual deps only
mvn -pl common/common-lusha test                # one module's tests only
mvn test -Dtest=ClassName                       # a single test class (any module)
mvn test -Dtest=ClassName#methodName            # a single test method
```

`infra/platform-cdk` is a 15th Java module but deliberately **outside** this reactor (own
`pom.xml`, own `mvn test` run from that directory) — see the SaaS platform section above.

No test in this repo calls a real Mailchimp/Lusha/LLM API or spends a Lusha credit. Each service's
macOS-Keychain integration test is opt-in (`PROSPECT_KEYCHAIN_IT=1`) and macOS-only. The
knowledge-backend module additionally has live-integration tests that need the stack running
(`QuestionControllerLiveIntegrationTest`, `...AnthropicLiveIntegrationTest`, `...StreamLiveIntegrationTest`
— see `docs/knowledge/local-run.md`), not part of the default `mvn test` run.

Node MCP adapters (`mcp/mailchimp-mcp`, `mcp/lusha-mcp`, `mcp/knowledge-mcp`, `mcp/gmail-mcp`):
`npm install`, then `npm start` (or `node index.js`) — no build step, no test suite.

`web/knowledge-web-app`: `npm install`, then `npm run dev` / `npm run build` (tsc -b + vite build) /
`npm test` (vitest).

`web/aloapp-web` (the SaaS product's own frontend, a different app from `web/knowledge-web-app`):
`npm install`, then `npm run dev` / `npm run build` (tsc -b + vite build) / `npm test` (vitest) /
`npm run e2e` (Playwright, real browser + route-mocked backend — `npx playwright install chromium`
once first if the browser binary isn't already present).

`mcp/email-mcp` (Python, own venv, outside Maven/npm entirely): `pytest` for tests, `ruff check .`
for lint (config in its `pyproject.toml`). Entry points `email-mcp` (the server) and
`email-mcp-auth` (per-account OAuth authorization) are installed via the package itself.

Running the compiled services directly:

```bash
java -jar services/mailchimp-service/target/mailchimp-service-1.0.0.jar   # :8080
java -jar services/lusha-service/target/lusha-service-1.0.0.jar           # :8081
```

Nothing is called at startup on either — the only automatic activity is mailchimp-service's daily
campaign-export scheduler. There is deliberately no Lusha scheduler, since Lusha calls spend
credits and must always be an explicit decision.

## Architecture within Mailchimp/Lusha

- `common-core` is provider-agnostic: dedup, execution tracking, Excel export, HTTP retry/error
  translation, logging, the macOS Keychain adapter, the shared error-response shape. It knows
  nothing about Mailchimp or Lusha.
- `common-mailchimp` and `common-lusha` each depend only on `common-core`, never on each other.
  `common-mailchimp` includes "import contacts from a file" — it reads a file, it never calls
  Lusha.
- Each `services/*-service` is a thin Spring Boot wrapper around its one `common-*` module.
- Each `mcp/*-mcp` is a Node stdio adapter that calls its paired service's REST API and can start
  the backend jar itself via `ensure_api_running` if it isn't already running.
- Files and logs both default to `~/Downloads/prospect-automation/` (`mailchimp/`, `lusha/`,
  `imports/`, `logs/`), configurable per-service via `app.export.base-directory` — keep both
  services' values equal unless you're deliberately breaking the chained-flow handoff (README §8).
  `execution.log` carries an `executionId` matching each call's HTTP response, and is the file to
  grep first.

## Architecture within the knowledge domain

RAG Q&A stack: `web/knowledge-web-app` (React/Vite) → `knowledge-backend` (Spring Boot, LLM
orchestration + prompt assembly) → `knowledge-retrieval-service` (Spring Boot, OpenSearch
retrieval) + `embedding-service` (Python/FastAPI sidecar, outside the Maven reactor). `knowledge-mcp`
is a separate stdio entry point into `knowledge-retrieval-service`. Needs Docker (OpenSearch) to run
the full stack locally. The frozen Web↔Backend and Backend↔Retrieval contracts are in
`docs/knowledge/contracts.md`; the full local-run procedure is in `docs/knowledge/local-run.md`.
AWS Lambda support is groundwork only (a compiled-but-untested `RetrievalServiceLambdaHandler`, a
verified `Dockerfile.lambda`, a documented-but-unimplemented SSE streaming strategy) — nothing here
actually deploys to AWS.

## Architecture within the aloApp SaaS platform

`web/aloapp-web` (React/Vite) → API Gateway (TOKEN Lambda Authorizer, validates the JWT
`common-platform` issued) → each product's Lambda handler, which composes its own `common-*`
module with `common-platform`'s `EntitlementChecker`/`UsageChecker`/`AuditRepository`/Stripe
gateway. Every Lambda writes one audit record per call (`errorCode`/`durationMs` included) via
`AuditRepository` — write-only, `execution.log`'s SaaS-mode equivalent. `infra/platform-cdk`'s
`PlatformStack` is the single source of truth for what's actually deployed (DynamoDB tables,
Secrets Manager secrets, IAM grants, routes) — read `PlatformStack.java` directly rather than
trusting a resource count written down anywhere else, including this file.

Meeting's SaaS path specifically: `web/aloapp-web`, or `mcp/knowledge-mcp` itself run with
`ALOAPP_MODE=saas` (**not** a separate `meeting-mcp` package — the same adapter that talks to
`knowledge-retrieval-service` in its default `ALOAPP_MODE=local` mode was extended with a second,
distinct code path gated by that env var; see `mcp/knowledge-mcp/index.js`'s own header comment,
which explicitly warns the two modes are unrelated products) → `meeting-service`'s Lambdas →
`common-meeting` → OpenSearch Serverless (AOSS) for retrieval + a DynamoDB table for document
metadata + S3 for the original files, with `services/embedding-service` reused as a container-image
Lambda (SigV4 Function URL, internal-only) for embeddings. This does **not** go through
`knowledge-backend`/`knowledge-retrieval-service` at all — see the SaaS platform section above and
`docs/knowledge/opensearch-serverless-aws-findings.md` for AOSS-specific gotchas (filtered k-NN
queries, bulk-response error checking, no caller-supplied `_id`, no `_delete_by_query`) that don't
apply to the knowledge domain's own Docker-hosted OpenSearch.
