# aloApp

Two independent, **100% local, backend-only** Spring Boot services — one for Mailchimp, one for
Lusha — each with its own MCP adapter, so either can be deployed, versioned, and driven by an
LLM/MCP client on its own. There is no frontend, no database, and no LLM inside either service —
just a small set of deterministic HTTP operations with an OpenAPI contract precise enough that a
model can pick the right one on its own.

This monorepo is the result of splitting what used to be one combined Mailchimp+Lusha
application into two fully separate services. Neither service has a compile-time dependency on
the other.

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
│   └── lusha-service/          Spring Boot app, port 8081. Depends on common-core +
│                               common-lusha only.
└── mcp/
    ├── mailchimp-mcp/          Node stdio MCP adapter → mailchimp-service.
    └── lusha-mcp/              Node stdio MCP adapter → lusha-service.
```

Each service and each MCP adapter ships as its own **`1.0.0`** — the first release of this split
architecture.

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
- **Java 17**, **Maven 3.9+**.
- **Node.js** (for the two MCP adapters) with `npm`.
- No admin rights, no `sudo`, no Docker, no database.

## 4. Building everything

From the repo root:

```bash
mvn clean install
```

This builds `common-core`, `common-mailchimp`, `common-lusha`, `mailchimp-service`, and
`lusha-service`, in that order, running each module's tests. To build one service and the
modules it actually depends on (skipping the other service and its library):

```bash
mvn -pl services/mailchimp-service -am install
```

Then install each MCP adapter's Node dependencies:

```bash
cd mcp/mailchimp-mcp && npm install
cd ../lusha-mcp && npm install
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
