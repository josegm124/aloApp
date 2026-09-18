# aloApp

**SaaS status (2026-09-14):** F001–F005 core backend, Stage 1 production MCP/shared auth, Stage 2
AWS deployment, Stage 3 backend/authorization/MCP flow verification, and Stage 4 credential
onboarding are all COMPLETE / FROZEN. `AloAppPlatformStack` is deployed and live (account
830814652644, us-east-1) - 21 Lambdas, 8 DynamoDB tables, 2 Secrets Manager secrets, 1 API Gateway
REST API with a TOKEN authorizer. Auth is verified end-to-end against the live API
(register/login/JWT issuance/refresh-token persistence), the full MCP client → adapter →
auth/session → API Gateway → Authorizer → entitlement → Lambda path is verified end-to-end for
Lusha, Mailchimp, and Gmail using a real (no-mocks) `@modelcontextprotocol/sdk` client against the
live deployment, and Mailchimp/Lusha users can mint a one-time link (`get_setup_link`) to connect
their own provider API key directly to aloApp - verified end-to-end with controlled test data
(never a real provider credential). See
[EPCC_PLAN.md §15](EPCC_PLAN.md#15-stage-1--production-mcp-and-shared-aloapp-sessions--complete--frozen),
[§16](EPCC_PLAN.md#16-stage-2--aws-dev-deployment--stage_2_status--complete--frozen),
[§17](EPCC_PLAN.md#17-stage-3--backendauthorizationmcp-flow-verification--stage_3_status--complete--frozen),
and [§18](EPCC_PLAN.md#18-stage-4--credential-onboarding--stage_4_status--complete--frozen)
and [shared MCP sessions](mcp/shared/README.md) for details. Each independently launched MCP
configuration requires its own F001 login/token family and stable session identity. The
local-domain orientation below predates the SaaS additions. **This paragraph is a frozen record of
the Stage 1-4 closure state specifically (2026-09-14) — its resource counts are what was verified
at that time, not necessarily today's; see the next paragraph for current status.**

**Current status (2026-09-17):** Meeting Knowledge Assistant V1 (the SaaS-native
`common-meeting`/`meeting-service` product, §5 in `EPCC_PLAN.md` — distinct from the
`knowledge-backend` demo below) and a full Release Hardening pass are also COMPLETE / FROZEN.
`AloAppPlatformStack` now deploys all **five** SaaS products (Mailchimp, Lusha, Gmail, Meeting,
plus platform-service's own auth/billing) and `web/aloapp-web`'s DEV hosting (private S3 +
CloudFront, live at the stack's `WebAppUrl` output) as one stack. Don't trust a specific Lambda/
table/secret count written down anywhere in prose, including here — read
`infra/platform-cdk/src/main/java/com/cead/platform/infra/PlatformStack.java` directly, or run
`aws cloudformation describe-stacks --stack-name AloAppPlatformStack` (profile `aloapp-dev`,
region `us-east-1`), for the real current count.

**Current status (2026-09-18):** GCP Terraform Infrastructure Gate (`common-gcp-terraform`/
`services/gcp-terraform-service`/`mcp/gcp-terraform-mcp`) — one of the two final new V1 products —
is implemented and fully tested (unit, Lambda-handler, CDK synth/resource-count, MCP adapter), a
sixth SaaS product alongside Mailchimp/Lusha/Gmail/Meeting/platform-service's own auth-billing. A
stateless, deterministic backend gate (no provider credentials, no local mode) over a small, editable
catalog of supported GCP services — see [`mcp/gcp-terraform-mcp/README.md`](mcp/gcp-terraform-mcp/README.md)
and [`common/common-gcp-terraform/README.md`](common/common-gcp-terraform/README.md). Standalone
paid product, deliberately not folded into the existing FULL_BUNDLE composition. **Not yet
deployed** — CDK changes are code-complete and tested via synth, but no `cdk deploy` has run for
this feature; see this feature's own termination report for exact status before deploying.

Creative Direction / Visual Prompt Gate (`common-creative-direction`/`services/creative-direction-service`/
`mcp/creative-direction-mcp`) — the second and last of the two final new V1 products — is also
implemented and fully tested, a seventh SaaS product. Stateless: never generates, stores, or
validates an image, prompt, or brief — it only completes a creative brief from a small catalog of
abstract, per-sector design principles (never a specific brand's identity). See
[`mcp/creative-direction-mcp/README.md`](mcp/creative-direction-mcp/README.md) and
[`common/common-creative-direction/README.md`](common/common-creative-direction/README.md).
Standalone paid product, same not-in-FULL_BUNDLE and not-yet-deployed status as GCP Terraform above.

**Open, not a Stage 3/4 gap:** `aloapp/platform/google-oauth-client` remains a placeholder - a real
Google Cloud OAuth client has not been provisioned, so live Gmail E2E against the real provider is
blocked pending that. Real-provider validation for all three products (real Mailchimp account, real
Lusha credits, real Google OAuth/Gmail inbox) is deliberately deferred to the production acceptance
test, not part of Stage 3 or Stage 4. See [`infra/platform-cdk/README.md`](infra/platform-cdk/README.md) for
exact status.

Four independent product domains, each split into single-responsibility modules with its own
MCP adapter, so any one can be deployed, versioned, and driven by an LLM/MCP client on its own:

- **Mailchimp** and **Lusha** — two **100% local, backend-only** Spring Boot services, no
  frontend, no database, no LLM inside either. The result of splitting what used to be one
  combined Mailchimp+Lusha application; neither has a compile-time dependency on the other.
- **Meeting Knowledge Assistant** ("knowledge-*") — a RAG Q&A stack (web frontend, orchestration
  backend, OpenSearch retrieval, Python embedding sidecar) folded in from a sibling project,
  restructured the same way before joining this repo. It's a genuinely unrelated domain — it
  doesn't share a database, secrets store, or any business logic with Mailchimp/Lusha — kept here
  only because it follows the same "single responsibility per module" rule that lets it live
  alongside the others without colliding. See [§11](#11-meeting-knowledge-assistant-a-third-unrelated-domain)
  for details. **Note:** this is the original, single-tenant, no-auth demo — a separate, newer SaaS
  product (`common-meeting`/`meeting-service`) also called "Meeting Knowledge Assistant" now exists
  too; see the SaaS section immediately below for how they differ.
- **email-mcp** — a standalone, local, read-only Gmail MCP server (Python), unrelated to
  everything else here. See [§12](#12-email-mcp-a-fourth-unrelated-domain).

The rest of this README (§2-10) covers Mailchimp/Lusha specifically. §1-12 as a whole predates the
SaaS platform described above (lines 3-27) and below — it documents the original local-only tools,
kept exactly as they were; nothing in §1-12 changed to make room for the SaaS platform.

**The SaaS platform, in one paragraph** (full detail in `infra/platform-cdk/README.md`,
`EPCC_PLAN.md`, `epcc-progress.md` — this paragraph is deliberately not a duplicate of those):
`common-platform`/`services/platform-service` is a shared, provider-agnostic control plane (auth,
Stripe billing, entitlements, usage/quota, audit) that `services/mailchimp-service`,
`services/lusha-service`, `services/gmail-service` (a **fifth** product domain,
`common/common-gmail` + `mcp/gmail-mcp`, SaaS-only — Gmail OAuth needs the platform's own
callback/refresh machinery), and `services/meeting-service` (the SaaS-native Meeting Knowledge
Assistant — **not** `knowledge-backend`, see the note above) each depend on **at the service layer
only**, never at the `common-*` layer — `common-mailchimp` still depends on nothing but
`common-core`. `infra/platform-cdk` (a CDK Java app, its own reactor, outside `mvn clean install`
from the root) deploys all five products' Lambdas plus `web/aloapp-web` (a distinct app from
`web/knowledge-web-app`) as one live stack, `AloAppPlatformStack`, in AWS account `830814652644`
/ `us-east-1`.

---

## Quick orientation (read this first, especially if you're an LLM opening this repo cold)

**What this actually is**: not one product. It's four independent tools that happen to share one
Git repo and one Maven reactor, because each was split (or folded in from a sibling project) to
follow the same rule — *no domain may have a compile-time or runtime dependency on another* —
which is what lets them coexist here without becoming a second monolith. If you're here to work
on one domain, you can safely ignore the other three; nothing you do in one can break another
(and if it does, that's a bug in this isolation, not an acceptable tradeoff — see "How this repo
grows" below).

| Domain | Stack | Lives in | Talk to it via |
|---|---|---|---|
| **Mailchimp** | Java 17 / Spring Boot | `common/common-mailchimp`, `services/mailchimp-service`, `mcp/mailchimp-mcp` | REST on `:8080`, or `mailchimp-mcp` over stdio |
| **Lusha** | Java 17 / Spring Boot | `common/common-lusha`, `services/lusha-service`, `mcp/lusha-mcp` | REST on `:8081`, or `lusha-mcp` over stdio |
| **Meeting Knowledge Assistant** | Java 21 + Python + Node/React | `common/common-knowledge`, `services/knowledge-backend`, `services/knowledge-retrieval-service`, `services/embedding-service`, `mcp/knowledge-mcp`, `web/knowledge-web-app` | Web UI, REST, or `knowledge-mcp` over stdio |
| **email-mcp** | Python | `mcp/email-mcp` | `email-mcp` over stdio only — no REST, no UI |

Read §1-10 for Mailchimp/Lusha, §11 for the knowledge domain, §12 for email-mcp. Each domain's own
component directories also have their own READMEs with more detail than this file carries. **This
table is the original four local-only domains only** — it does not include Gmail (a fifth product,
SaaS-only) or the `common-platform`/`infra/platform-cdk`/`web/aloapp-web` SaaS layer; see "The SaaS
platform, in one paragraph" above for those.

**Don't take any status claim in this README on faith — re-verify it, it's cheap:**

```bash
JAVA_HOME=/path/to/jdk-21 mvn clean install    # from repo root: all 14 Java modules, healthy = all SUCCESS
git log --oneline -5                            # what actually landed recently
git remote -v && git status                     # what's pushed vs. local-only
```

As of the last verified session: pushed to `github.com/josegm124/aloApp`, branch `main`. Tag
`v1.0.0` exists locally (Mailchimp/Lusha's first release) but was **not** pushed — check `git tag`
and `git ls-remote --tags origin` if that matters to what you're doing.

**Cross-domain gotchas that aren't obvious from any single file:**

- **Two JDKs, one reactor.** Mailchimp/Lusha target Java 17; the knowledge-* modules require
  Java 21. Building the whole repo needs `JAVA_HOME` on a JDK 21 — it still emits correct Java 17
  bytecode for the other modules. Building with a JDK 17 `JAVA_HOME` fails the knowledge-* modules
  with a bytecode-version mismatch, not a clear "wrong Java version" message — if you see
  `class file version 65.0 ... only recognizes ... 61.0`, this is why.
- **Port collision by default.** `mailchimp-service`/`knowledge-backend` both default to `:8080`;
  `lusha-service`/`knowledge-retrieval-service` both default to `:8081`. Fine individually, breaks
  if you run one from each pair at once — see §11 for the env vars to change.
- **Three unrelated secrets strategies, on purpose, not inconsistency**: macOS Keychain
  (Mailchimp/Lusha, §5), plain env vars (knowledge domain, §11), GNOME Keyring (email-mcp, §12).
  Don't try to unify these — the domains don't share a deployment target, so there's nothing to
  unify for.
- **The knowledge-* Maven modules have their own parent POM lineage**, not this repo's root
  `alo-app` pom — see §1. A past mistake worth not repeating: when these modules were first folded
  in, their `<parent>` still pointed (via `relativePath`) at a *different* reactor pom that only
  happened to resolve because it was cached in `~/.m2` from building the sibling project earlier.
  It looked fine until that cache was cleared. If you fold in a fifth domain the same way, purge
  `~/.m2` for its groupId and do a clean build before trusting it compiles here.

**How this repo grows** (the pattern used twice already, for the knowledge domain and for
email-mcp): a candidate project gets restructured *in its own repo first* into
single-responsibility pieces mirroring this layout (`common/`, `services/`, `mcp/`, `web/` as
needed), verified there, and only then copied in — never moved, so the source project stays
intact and independently versioned. After copying, verify the same three things every time: (1)
`mvn dependency:tree` on the new and existing modules shows zero cross-domain references in
either direction, (2) if it ships an MCP adapter, a real MCP client sees only that adapter's own
tools, (3) no secret, token, or credential file rode along in the copy — check the source
project's own `.gitignore` before copying, don't assume.

---

## Table of contents

1. [Layout](#1-layout)
2. [Why two services instead of one](#2-why-two-services-instead-of-one)
3. [Requirements](#3-requirements)
4. [Building everything](#4-building-everything)
5. [Registering secrets in the macOS Keychain](#5-registering-secrets-in-the-macos-keychain)
6. [Running the services](#6-running-the-services)
7. [Wiring up the MCP servers](#7-wiring-up-the-mcp-servers)
8. [The chained flow: Lusha search → Mailchimp import](#8-the-chained-flow-lusha-search--mailchimp-import)
9. [Where files and logs go](#9-where-files-and-logs-go)
10. [Running the tests](#10-running-the-tests)
11. [Meeting Knowledge Assistant (a third, unrelated domain)](#11-meeting-knowledge-assistant-a-third-unrelated-domain)
12. [email-mcp (a fourth, unrelated domain)](#12-email-mcp-a-fourth-unrelated-domain)

---

## 1. Layout

```
aloApp/
├── pom.xml                     Maven reactor (parent) — packaging=pom
├── common/
│   ├── common-core/            Provider-agnostic: dedup, execution tracking, Excel export,
│   │                           HTTP retry/error translation, logging, the macOS Keychain
│   │                           adapter, the shared error-response shape. Knows nothing about
│   │                           Mailchimp or Lusha.
│   ├── common-mailchimp/       Everything Mailchimp-specific, plus the "import contacts from a
│   │                           file" capability (it never calls Lusha — it only reads a file).
│   └── common-lusha/           Everything Lusha-specific: search, enrich, credit guardrails.
├── services/
│   ├── mailchimp-service/      Spring Boot app, port 8080. Depends on common-core +
│   │                           common-mailchimp only.
│   ├── lusha-service/          Spring Boot app, port 8081. Depends on common-core +
│   │                           common-lusha only.
│   ├── knowledge-backend/      Spring Boot app, port 8080 (default). Unrelated domain — see §11.
│   ├── knowledge-retrieval-service/  Spring Boot app, port 8081 (default). See §11.
│   └── embedding-service/      Python/FastAPI, port 8082 (default), outside the Maven reactor.
│                               See §11.
├── mcp/
│   ├── mailchimp-mcp/          Node stdio MCP adapter → mailchimp-service.
│   ├── lusha-mcp/              Node stdio MCP adapter → lusha-service.
│   ├── knowledge-mcp/          Node stdio MCP adapter → knowledge-retrieval-service. Unrelated
│   │                           domain — see §11.
│   └── email-mcp/              Python stdio MCP server, read-only Gmail across 3 accounts. No
│                               paired backend — talks to Gmail API + GNOME Keyring directly.
│                               Unrelated domain — see §12.
├── web/
│   └── knowledge-web-app/      React/Vite frontend for the knowledge domain. Nothing else in
│                               this repo has a frontend.
└── docs/
    └── knowledge/              Discovery notes, frozen contracts, local-run guide — knowledge
                                domain only.
```

`common/common-knowledge`, `services/knowledge-backend`, and `services/knowledge-retrieval-service`
are aggregated into this repo's Maven reactor for build convenience, but are their **own** Maven
lineage: own parent (`spring-boot-starter-parent:3.3.4` directly, not this repo's root pom), own
groupId (`com.meetingknowledge`, not `com.cead`), own Java version (21, not 17), own versioning
scheme (`0.1.0-SNAPSHOT`, not this repo's `1.0.0`). That's deliberate, not an oversight — see §11.

Each Mailchimp/Lusha service and MCP adapter ships as its own **`1.0.0`** — the first release of
this split architecture. The knowledge-* modules keep the `0.1.0-SNAPSHOT` versioning they had
before joining this repo.

## 2. Why two services instead of one

Deploying "the Lusha thing" used to mean shipping Mailchimp code along with it, and one combined
MCP tool list an LLM had to read through for everything. Now:

- `mailchimp-service`'s Maven module has **zero** compile-time dependency on Lusha code, and
  `lusha-service` has zero dependency on Mailchimp code — verified by `mvn dependency:tree` on
  each, not just by folder layout.
- Each has its own MCP server exposing only its own tools.
- Each can be deployed, scaled, and versioned independently.

The one thing this repo does **not** do anymore is offer a single call that searches Lusha and
adds the results straight to a Mailchimp audience — see [§8](#8-the-chained-flow-lusha-search--mailchimp-import)
for why, and how to reproduce that flow with two calls instead of one.

## 3. Requirements

- macOS (the credential store is the macOS Keychain) for actually calling Mailchimp or Lusha.
  The services build and boot on any platform — `mvn test` and `mvn package` do not require
  macOS — but `GET /api/v1/system/configuration` and every provider-calling endpoint need
  `/usr/bin/security` to exist, which is macOS-only.
- **Java 17**, **Maven 3.9+** for Mailchimp/Lusha. The knowledge-* modules (§11) need **Java 21**
  instead — set `JAVA_HOME` to a JDK 21 to build the whole repo's reactor in one pass; it still
  compiles correct Java 17 bytecode for mailchimp-service/lusha-service.
- **Node.js** (for the three MCP adapters, plus the knowledge domain's frontend) with `npm`.
- No admin rights, no `sudo`, no database — for Mailchimp/Lusha. The knowledge domain (§11) does
  need Docker, for OpenSearch and the embedding sidecar.

## 4. Building everything

From the repo root:

```bash
mvn clean install
```

This builds all 9 Maven modules — `common-core`, `common-mailchimp`, `common-lusha`,
`common-knowledge`, `mailchimp-service`, `lusha-service`, `knowledge-backend`, and
`knowledge-retrieval-service` — running each module's tests. **Needs `JAVA_HOME` pointed at a
JDK 21** (see §3/§11) for the knowledge-* modules to compile; it still produces Java 17 bytecode
for mailchimp-service/lusha-service. To build one service and the modules it actually depends on
(skipping everything else):

```bash
mvn -pl services/mailchimp-service -am install
```

Then install each MCP adapter's Node dependencies:

```bash
cd mcp/mailchimp-mcp && npm install
cd ../lusha-mcp && npm install
cd ../knowledge-mcp && npm install   # unrelated domain, see §11
```

## 5. Registering secrets in the macOS Keychain

Secrets are **never** stored in source, in `application.yml`, in Git, in a log, in an exported
file, or in any HTTP response. They live in the macOS login Keychain and are read at call time.
Both services share the same Keychain **service** name, `prospect-automation`, so registering
once covers both.

```bash
security add-generic-password -s prospect-automation-mailchimp-clave-apy -w
security add-generic-password -s prospect-automation-mailchimp-api-key -w
security add-generic-password -s prospect-automation-lusha-api-apy -w
```

| Keychain service (the `-s` value) | Used by | What to paste |
|---|---|---|
| `prospect-automation-mailchimp-clave-apy` | mailchimp-service | Your Mailchimp Marketing API key. |
| `prospect-automation-mailchimp-api-key` | mailchimp-service | The data-centre prefix, e.g. `us21`. **Optional** — derived from the API key's `-<dc>` suffix if you skip it. |
| `prospect-automation-lusha-api-apy` | lusha-service | Your Lusha API key. |

Verify what is registered — this returns presence only, never a value:

```bash
curl -s http://localhost:8080/api/v1/system/configuration | python3 -m json.tool   # mailchimp-service
curl -s http://localhost:8081/api/v1/system/configuration | python3 -m json.tool   # lusha-service
```

## 6. Running the services

```bash
java -jar services/mailchimp-service/target/mailchimp-service-1.0.0.jar   # http://localhost:8080
java -jar services/lusha-service/target/lusha-service-1.0.0.jar           # http://localhost:8081
```

Both can run at once — they use different ports. **Nothing is called at startup.** No Mailchimp
request, no Lusha request, no credit spent. The only automatic activity is mailchimp-service's
daily campaign-export scheduler, at its configured time; there is no Lusha scheduler, and there
must not be one — Lusha operations spend credits, so they are always somebody's explicit decision.

Interactive API docs, per service:

- mailchimp-service: <http://localhost:8080/swagger-ui.html>
- lusha-service: <http://localhost:8081/swagger-ui.html>

## 7. Wiring up the MCP servers

Add both to `claude_desktop_config.json` (macOS:
`~/Library/Application Support/Claude/claude_desktop_config.json`):

```json
{
  "mcpServers": {
    "mailchimp": {
      "command": "node",
      "args": ["/absolute/path/to/aloApp/mcp/mailchimp-mcp/index.js"]
    },
    "lusha": {
      "command": "node",
      "args": ["/absolute/path/to/aloApp/mcp/lusha-mcp/index.js"]
    }
  }
}
```

Restart Claude Desktop after editing that file. Each MCP server calls `ensure_api_running`
itself to start its backend jar if it isn't already up — see each adapter's own README for its
tool list and env-var overrides.

## 8. The chained flow: Lusha search → Mailchimp import

The old monolith had one endpoint, `POST /api/v1/workflows/lusha-to-mailchimp`, that searched
Lusha and added the results to a Mailchimp audience in a single call. That endpoint does not
exist anymore — Lusha and Mailchimp are now separate services with separate MCP servers, and
neither calls the other.

The same outcome is now two calls, across two servers, with the file as the handoff:

```
1. lusha-mcp:      lusha_search_prospects(filters, confirmSpend: true, maxRevealCredits: ...)
                   → writes ~/Downloads/prospect-automation/lusha/lusha_prospects_....xlsx
                   → returns { file: { filePath: "..." }, ... }

2. mailchimp-mcp:  import_contacts_from_file(filePath: <that path>, audienceName, campaignName)
                   → creates/reuses the audience, creates an empty draft campaign, upserts contacts
```

An LLM holding both MCP servers can chain these itself: run the search, read `file.filePath`
from the result, and pass it straight to the import tool. This is why **both services must be
configured with the same `app.export.base-directory`** (see each `application.yml`) — the
import endpoint validates that `filePath` lives under its own configured Lusha export
subdirectory, which only lines up if both services agree on the shared base directory. The
default (`~/Downloads/prospect-automation`) already agrees out of the box; only change it in one
place if you change it in the other.

## 9. Where files and logs go

Both services default to the same base directory, `~/Downloads/prospect-automation/`
(configurable independently via each service's `app.export.base-directory` — see §8 for why
they should usually be left equal):

```
~/Downloads/prospect-automation/
├── mailchimp/   mailchimp_all_campaigns_....xlsx, mailchimp_campaign_<id>_....xlsx
├── lusha/       lusha_prospects_....xlsx
├── imports/     contacts_from_file_import_....xlsx (written by mailchimp-service's import)
└── logs/        execution.log, application.log, warn.log, error.log, archive/
```

Both services log to the same `logs/` directory by default (each as its own process, appending
independently) — `execution.log` is still the file to grep, and every line carries the
`executionId` that also appears in that call's HTTP response.

## 10. Running the tests

```bash
mvn test
```

Runs every module's test suite. No test in this repo calls a real Mailchimp or Lusha API, and no
test can consume a Lusha credit — the same guarantee the original monolith had. One test per
service's Keychain contract is macOS-only and opt-in (`PROSPECT_KEYCHAIN_IT=1`), unchanged from
before.

This also runs the knowledge-* modules' tests (§11) — they build fine on any platform, no live
infra needed for the default test suite.

## 11. Meeting Knowledge Assistant (a third, unrelated domain)

`common/common-knowledge`, `services/knowledge-backend`, `services/knowledge-retrieval-service`,
`services/embedding-service`, `mcp/knowledge-mcp`, and `web/knowledge-web-app` are a RAG Q&A
assistant folded in from a sibling project (`aloChatDue`), not a Mailchimp/Lusha feature. It
shares nothing at the business-logic level with the rest of this repo — no `Prospect` record, no
`SecretProvider`/Keychain, no `ErrorCode` vocabulary, no dedup strategy. It lives here purely
because it was restructured to follow the same single-responsibility-per-module rule (see
`docs/knowledge/contracts.md` and each component's own README) before joining, so it can sit
alongside Mailchimp/Lusha without either side depending on the other — verified the same way as
in §2, by `mvn dependency:tree` on the knowledge-* modules showing zero Mailchimp/Lusha references
and vice versa.

**What's different from the rest of this repo** (don't assume §3-10 apply here):

- **Requires Java 21** (not 17), plus Docker (OpenSearch, the embedding sidecar) and Node.js for
  both `web/knowledge-web-app` and `mcp/knowledge-mcp`. `mvn clean install` from the repo root
  needs `JAVA_HOME` set to a JDK 21 for the reactor to compile these modules — it still produces
  correct Java 17 bytecode for mailchimp-service/lusha-service, so one JDK 21 install covers the
  whole repo.
- **Secrets are plain environment variables** (`LLM_API_KEY`, `OPENSEARCH_PASSWORD`, see
  `.env.example`), not the macOS Keychain — this domain runs on any OS, unlike Mailchimp/Lusha.
  A `SecretSource` extension point exists in `common-knowledge` for a future Secrets
  Manager/SSM-backed implementation (not wired in yet — see that module's Javadoc).
- **Has a frontend** (`web/knowledge-web-app`) and needs external infrastructure (OpenSearch +
  its `finkok-manual` index, restored from a separate `la-macchinna` repo) — nothing else here
  needs either.
- **Port collision if you run everything at once**: `knowledge-backend` defaults to `8080` (same
  as mailchimp-service) and `knowledge-retrieval-service` defaults to `8081` (same as
  lusha-service) — each domain was designed in isolation. Running both stacks simultaneously
  needs `BACKEND_PORT`/`MCP_PORT` env vars set on one side; there's no other conflict since they
  don't share a base directory, a Keychain service name, or any config.
- **`knowledge-mcp`'s tool list is separate** from mailchimp-mcp/lusha-mcp — verified the same way
  as the others (a real MCP client sees only `ensure_api_running`, `check_configuration`,
  `search_knowledge` when connected to it).
- **AWS Lambda groundwork, not a deployment**: `knowledge-retrieval-service` has a
  `RetrievalServiceLambdaHandler` (compiles, untested end-to-end) and `embedding-service` has a
  verified `Dockerfile.lambda`; `knowledge-backend`'s SSE streaming endpoint has a documented
  Lambda strategy (Function URL with `RESPONSE_STREAM`) but no code changes yet. None of this repo
  actually deploys to AWS. Details in each service's own README.

**For everything else** — running the full stack locally, the frozen Web↔Backend and
Backend↔Retrieval contracts, the RAG mechanism itself, troubleshooting — see
[`docs/knowledge/local-run.md`](docs/knowledge/local-run.md) and
[`docs/knowledge/contracts.md`](docs/knowledge/contracts.md), plus the README in each of
`services/knowledge-backend`, `services/knowledge-retrieval-service`, `services/embedding-service`,
`mcp/knowledge-mcp`, and `web/knowledge-web-app`.

## 12. email-mcp (a fourth, unrelated domain)

`mcp/email-mcp` is a standalone, local, read-only MCP server (Python) for three Gmail accounts —
folded in from a separate personal utility project, not built for or by any of the other domains
in this repo. It shares nothing with them: no shared code, no shared secrets store, no shared
base directory, and — unlike every other `mcp/*` adapter here — **no paired backend service**. It
talks directly to the Gmail API and to the OS credential store; there is nothing under `services/`
for it to call.

**What's different from everything else in this repo:**

- **Python, not Java or Node** — its own `pyproject.toml`/venv, entirely outside the Maven
  reactor and outside `npm`.
- **Secrets live in GNOME Keyring** (Freedesktop Secret Service), not the macOS Keychain
  (Mailchimp/Lusha) and not plain env vars (the knowledge domain) — this is a third, distinct
  secrets strategy, and it only works on Linux with a Secret Service backend unlocked. See its
  own README's "Seguridad de los tokens en Ubuntu" section.
- **Needs a real Google Cloud OAuth client** (`mcp/email-mcp/credentials/client_secret.json`,
  gitignored, never committed) that you create yourself — this repo ships no credential for it,
  by design.
- **Linux-only as documented** (GNOME Keyring); it was not ported to or tested on macOS, unlike
  the rest of this repo which targets macOS for its Keychain use.

**Setup**: see [`mcp/email-mcp/README.md`](mcp/email-mcp/README.md) for the full flow (create the
venv, obtain a Google OAuth client, authorize each account with `email-mcp-auth`, wire it into an
MCP client). Nothing here needs `mvn` or `npm`.
