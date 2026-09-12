# Exploration: aloApp (whole repository)

**Date**: 2026-09-12 | **Scope**: Medium | **Status**: ✅ Complete

## 1. Foundation (What exists)

**Tech stack**: Polyglot monorepo, one Maven reactor + three independent toolchains.
- Mailchimp/Lusha domain: Java 17, Spring Boot 3.5.3, Maven.
- Meeting Knowledge Assistant domain: Java 21 (own Spring Boot 3.3.4 lineage) + Python/FastAPI
  (embedding sidecar) + Node/React (Vite) frontend.
- email-mcp domain: Python 3.12, hatchling, own venv — entirely outside Maven and npm.

**Architecture**: Four independent product domains sharing one repo/reactor under one hard rule —
no domain has a compile-time or runtime dependency on another (verified via `mvn dependency:tree`
per module). Each domain = `common/*` (business logic) + `services/*` (Spring Boot REST wrapper) +
`mcp/*` (Node stdio MCP adapter calling that REST API), plus `web/*` only for the knowledge domain.

**Structure** (root `pom.xml`, groupId `com.cead`, packaging `pom`, 8 aggregated modules):
```
common/{common-core, common-mailchimp, common-lusha, common-knowledge}
services/{mailchimp-service, lusha-service, knowledge-backend, knowledge-retrieval-service, embedding-service}
mcp/{mailchimp-mcp, lusha-mcp, knowledge-mcp, email-mcp}
web/knowledge-web-app
docs/knowledge/   (contracts.md, local-run.md, current-rag-discovery.md, latency-report.md)
```
`embedding-service` is Python/FastAPI, outside the Maven reactor entirely. `common-knowledge` /
`knowledge-backend` / `knowledge-retrieval-service` are aggregated into the root reactor for build
convenience but keep their own parent POM (`spring-boot-starter-parent` directly), own groupId
(`com.meetingknowledge`), own version (`0.1.0-SNAPSHOT` vs. root's `1.0.0`).

**CLAUDE.md instructions**: Present at repo root (I authored it this session, `/init`). Key rules
codified there: two-JDK build requirement, default port collisions between domain pairs, three
deliberately-separate secrets strategies, the removed Lusha→Mailchimp chained endpoint, and the
"restructure in source repo first, then copy in" process for folding in a new domain.

## 2. Patterns (How it's built)

**Layering pattern (Mailchimp/Lusha)** — hexagonal-ish, three rings per domain:
- `common-core` (`common/common-core/src/main/java/com/cead/prospect/`): provider-agnostic
  primitives only — `domain/dedup/*` (a `Deduplicator` + pluggable `DeduplicationStrategy` per
  field: email/phone/domain/company), `domain/execution/*` (`ExecutionContext`/`ExecutionId` for
  correlating a call across logs and responses), `domain/export/*` + `infrastructure/export/*`
  (generic Excel export via Apache POI), `infrastructure/http/RetryExecutor` +
  `ProviderErrorTranslator` (shared retry/backoff and provider-error-to-`ErrorCode` mapping),
  `infrastructure/security/MacOsKeychainSecretProvider`, and the single
  `api/error/GlobalExceptionHandler` + `exception/ErrorCode` taxonomy used by every domain built on
  top. Knows nothing about Mailchimp or Lusha.
- `common-lusha` / `common-mailchimp`: each has its own `application/<domain>/*ExportCommand` +
  `*UseCase` (application layer), `infrastructure/<domain>/*Client`/`*ResponseMapper`/`*Dtos`
  (adapter layer talking to the real API), `domain/model/<domain>/*` (domain records). Same shape
  in both, e.g. `LushaExportCommand`→`ExportLushaProspectsUseCase`→`LushaHttpClient` mirrors
  `MailchimpExportCommand`→`ExportMailchimpCampaignsUseCase`→`MailchimpHttpClient`. Neither imports
  the other.
- `services/*-service`: thin Spring Boot app — REST controllers + `application.yml`, delegates
  straight into its one `common-*` use case.
- `mcp/*-mcp`: single-file Node adapter (`index.js`, 150-350 lines) using
  `@modelcontextprotocol/sdk`. Pure translator — calls the paired REST API via `fetch`, no business
  logic. Includes an `ensure_api_running`-style tool that spawns the backend jar itself if it's not
  already listening (`mcp/mailchimp-mcp/index.js:27-36` resolves `JAR_PATH`/`JAVA_BIN` from env
  vars with `~/.sdkman/candidates/java/current/bin/java` as the Java fallback). Long-running
  exports run as background jobs tracked in an in-memory `Map` (comment in
  `mailchimp-mcp/index.js:12-14`) so a multi-minute HTTP call doesn't time out the MCP round-trip.

**Error-handling pattern**: One `ErrorCode` enum (`common-core/.../exception/ErrorCode.java`) is
the entire public error contract — each code hardcodes its HTTP status and a doc-comment stating
whether a client may retry (400 → fix & retry; 402/503 → human must act, never auto-retry; 429 →
retry after provider-given delay; 502/500 → retry only if the op is idempotent). The single
`GlobalExceptionHandler` (`common-core`) turns every `ProspectAutomationException` subtype into the
same `ApiErrorResponse` shape, logs full context (including `executionId` from `ExecutionScope`,
correlatable with `execution.log`) but returns only the sanitized subset over the wire — comment at
the top of that file: "The caller never receives a stack trace or an unfiltered provider message."
The knowledge domain has its own parallel, unrelated `GlobalExceptionHandler` in
`services/knowledge-backend/.../web/` — not shared with common-core, by design (different error
vocabulary, no `ErrorCode` there).

**Credit-safety pattern (Lusha-specific)**: `ExportLushaProspectsUseCase` requires
`confirmSpend`/`maxRevealCredits` and throws `CreditRiskException` (HTTP 402, never auto-retried)
rather than silently spending credits. `ExportLushaProspectsUseCaseTest`
(`common-lusha/src/test/.../ExportLushaProspectsUseCaseTest.java`) documents this directly in its
class comment: "Most of these tests assert on what was *not* called. That is the point." No
Lusha-calling code runs without an explicit human-confirmed spend ceiling.

**Testing patterns**: JUnit 5 (`org.junit.jupiter`) + AssertJ (`assertThat`/`assertThatThrownBy`)
throughout the Java modules; `common-lusha` additionally pulls in OkHttp `mockwebserver` for
HTTP-client-level tests. Each `common-*` module has its own `src/test/.../support/` package with
hand-written fakes/stubs (e.g. `FakeSecretProvider`, `StubLushaClient`) rather than a mocking
framework — no Mockito dependency found in the modules checked. Test counts: common-core 8,
common-mailchimp 6, common-lusha 4, common-knowledge 1, knowledge-backend 10.
`web/knowledge-web-app` uses Vitest + Testing Library (`npm test` → `vitest run`).
`mcp/email-mcp` uses pytest (`pyproject.toml` `[tool.pytest.ini_options]`, `testpaths = ["tests"]`)
and ruff for lint (`select = ["E","F","I","UP","B","SIM"]`).

**Knowledge-domain RAG flow**: `web/knowledge-web-app` → `knowledge-backend`'s
`QuestionController` → `DefaultKnowledgeEngine` (implements both `KnowledgeEngine` and
`StreamingKnowledgeEngine`) → `KnowledgeRetriever` (delegates to `knowledge-retrieval-service` via
`McpKnowledgeRetriever`) + `PromptBuilder` → `LlmClient` (`AnthropicLlmClient` or `FakeLlmClient`,
selected by `LLM_PROVIDER` env var — `.env.example` defaults to `fake`). A code comment in
`DefaultKnowledgeEngine.answerStream` ("codex plan section 8") notes the streaming fallback: if the
configured `LlmClient` doesn't implement `StreamingLlmClient`, it delivers one full answer as a
single delta rather than branching into a separate engine. `knowledge-retrieval-service` wraps
OpenSearch (`OpenSearchRepository`/`OpenSearchKnnRepository`) behind a `KnowledgeSearchService`,
calling out to `embedding-service` (FastAPI, `sentence-transformers`) via
`HttpQueryEmbeddingProvider` for query-time embeddings only — document embeddings are produced
elsewhere (`docs/knowledge/current-rag-discovery.md`).

## 3. Constraints (What limits decisions)

**Technical**:
- Root reactor needs `JAVA_HOME` on a JDK 21 to compile the knowledge-* modules; still emits Java
  17 bytecode for mailchimp-service/lusha-service. A JDK 17 `JAVA_HOME` fails with an opaque
  `class file version 65.0 ... only recognizes ... 61.0` rather than a clear version error.
  `services/embedding-service` and `mcp/email-mcp` sit outside Maven/npm and must be built/run in
  their own toolchains.
- Default port collisions: mailchimp-service & knowledge-backend both `:8080`;
  lusha-service & knowledge-retrieval-service both `:8081`; embedding-service `:8082`. Running one
  service from each pair at once needs `BACKEND_PORT`/`MCP_PORT` overrides on one side.

**Quality**: No enforced coverage percentage found (no jacoco/coverage-threshold config seen in the
POMs inspected) — tests exist per module but are relatively few (4-10 files each for the Java
modules). No linter config found for Java; `mcp/email-mcp` is the only place with a declared lint
tool (`ruff`).

**Security**: Three deliberately separate, non-interoperating secrets stores — macOS Keychain
(`security add-generic-password`, service name `prospect-automation`, Mailchimp/Lusha only, macOS
required), plain env vars (`LLM_API_KEY`, `OPENSEARCH_PASSWORD`, knowledge domain, any OS), GNOME
Keyring via `secretstorage`/`keyring` (email-mcp, Linux-only, gated behind `sys_platform == 'linux'`
in `pyproject.toml`). `common-knowledge` has an unused `SecretSource` extension point
(`EnvSecretSource` is the only implementation) intended for a future Secrets-Manager-backed source
— not wired in. `mcp/email-mcp/credentials/` holds a gitignored, user-supplied Google OAuth client
secret; nothing is shipped in the repo for it.

**Operational**: Mailchimp/Lusha call nothing at startup — the only automatic activity is
mailchimp-service's daily campaign-export scheduler (`infrastructure/scheduling/
MailchimpDailyExportJob`); there is intentionally no Lusha scheduler since every Lusha call spends
credits. The knowledge domain needs Docker for OpenSearch to run the full stack locally
(`docs/knowledge/local-run.md`). AWS Lambda support in the knowledge domain is groundwork only — a
compiled-but-untested `RetrievalServiceLambdaHandler` and a verified `Dockerfile.lambda` for
embedding-service — nothing here actually deploys to AWS yet.

## 4. Reusability (What to leverage)

- New Mailchimp/Lusha-style features should extend the existing `application/<domain>/*Command` →
  `*UseCase` → `infrastructure/<domain>/*Client` chain rather than inventing a new shape — both
  existing domains already mirror each other exactly (§2).
- Cross-cutting concerns (retry, error taxonomy, export-to-Excel, dedup, execution correlation,
  Keychain secrets) already live in `common-core` and should be reused, not reimplemented per
  domain — that's the module's entire reason to exist.
- A fifth domain should follow the documented fold-in process (CLAUDE.md / README "How this repo
  grows"): restructure in its own repo first, verify `mvn dependency:tree` shows zero cross-domain
  references both ways, confirm any MCP adapter exposes only its own tools, and check the source
  repo's `.gitignore` before copying so no credential rides along.
- The Node MCP adapters are a reusable template (`ensure_api_running` pattern, in-memory
  background-job tracking for long calls) for any future REST-backed MCP server in this repo.

## 5. Handoff (What's next)

**For PLAN**: Any change must preserve the zero-cross-domain-dependency invariant; verify with
`mvn dependency:tree` on the affected module(s) before considering a change complete. Respect the
JDK 21 build requirement and the intentionally separate secrets strategies — don't propose
unifying them.

**For CODE**: Use `mvn -pl <module> -am install` / `mvn -pl <module> test` for scoped builds;
`mvn test -Dtest=ClassName#method` for one test. JUnit 5 + AssertJ + hand-written fakes is the
established Java test style — no Mockito is present, don't introduce it inconsistently. Node
adapters have no build step (`npm start`); `web/knowledge-web-app` uses Vite/Vitest;
`mcp/email-mcp` uses pytest + ruff.

**For COMMIT**: No CI config was found in this exploration (not checked in depth — worth a quick
`find . -path '*/.github/workflows/*'` before assuming none exists, if commit-gating matters).
Given the low test-file counts, a coverage regression is unlikely to be caught automatically —
manual review of test additions is warranted for non-trivial changes.

**Gaps**: No CI/workflow files were inspected in this pass. No Java linter/formatter config
(checkstyle/spotless) was found — unclear if one is enforced elsewhere (e.g. IDE-only). The
`common-knowledge` `SecretSource` extension point is unused/unwired — worth clarifying with the
user before building on it if a task touches knowledge-domain secrets.
