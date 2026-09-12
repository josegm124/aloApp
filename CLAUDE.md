# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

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
correct Java 17 bytecode for mailchimp-service/lusha-service either way):

```bash
mvn clean install                              # all 9 Java modules, build + test
mvn test                                        # all module test suites, no live infra needed
mvn -pl services/mailchimp-service -am install  # one service + its actual deps only
mvn -pl common/common-lusha test                # one module's tests only
mvn test -Dtest=ClassName                       # a single test class (any module)
mvn test -Dtest=ClassName#methodName            # a single test method
```

No test in this repo calls a real Mailchimp/Lusha/LLM API or spends a Lusha credit. Each service's
macOS-Keychain integration test is opt-in (`PROSPECT_KEYCHAIN_IT=1`) and macOS-only. The
knowledge-backend module additionally has live-integration tests that need the stack running
(`QuestionControllerLiveIntegrationTest`, `...AnthropicLiveIntegrationTest`, `...StreamLiveIntegrationTest`
— see `docs/knowledge/local-run.md`), not part of the default `mvn test` run.

Node MCP adapters (`mcp/mailchimp-mcp`, `mcp/lusha-mcp`, `mcp/knowledge-mcp`): `npm install`, then
`npm start` (or `node index.js`) — no build step, no test suite.

`web/knowledge-web-app`: `npm install`, then `npm run dev` / `npm run build` (tsc -b + vite build) /
`npm test` (vitest).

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
