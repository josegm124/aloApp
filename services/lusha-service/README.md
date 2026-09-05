# lusha-service

A **100% local, backend-only** Spring Boot service that searches Lusha for prospects and exports
them to `.xlsx` files. Part of the [aloApp](../../README.md) monorepo — see the root README for
how this fits together with `mailchimp-service`.

It is designed to be driven by an **LLM/MCP client** (see [`mcp/lusha-mcp`](../../mcp/lusha-mcp)),
not by a human clicking buttons. No frontend, no database, no LLM inside this service.

> **Lusha operations cost money.** Searching bills per result; revealing an email or phone bills
> again, per contact, per field. This service never contacts Mailchimp — it only searches and
> writes files.

## Running it

```bash
java -jar target/lusha-service-1.0.0.jar
```

Listens on `http://localhost:8081`.

```bash
curl -s http://localhost:8081/api/v1/system/health
```

## Secrets

Registered in the macOS Keychain under service `prospect-automation` (shared with
`mailchimp-service`; see the [root README §5](../../README.md#5-registering-secrets-in-the-macos-keychain)):

```bash
security add-generic-password -s prospect-automation-lusha-api-apy -w
```

`GET /api/v1/system/configuration` reports whether it is registered, without ever returning the
value.

## Endpoints

| Method | Path | Cost | Purpose |
|---|---|---|---|
| `GET` | `/api/v1/system/health` | free | Is the backend up? |
| `GET` | `/api/v1/system/configuration` | free | Is the Lusha credential registered? |
| `POST` | `/api/v1/lusha/prospects/export` | **credits** | Search prospects, optionally reveal, export |
| `GET` | `/api/v1/lusha/filters/{filterType}` | free | Valid values for a Lusha filter |

Interactive docs: <http://localhost:8081/swagger-ui.html> · Machine-readable:
<http://localhost:8081/v3/api-docs>

## How Lusha behaves

Lusha v3 separates **search** from **reveal**, and this service uses that separation on purpose:

```
POST /v3/contacts/prospecting   →  previews: name, title, company. No email, no phone.
POST /v3/contacts/enrich        →  unlocks emails/phones for the ids you choose.  ← this is what costs
```

Order of operations on every run: validate locally → resolve seniority names to Lusha's numeric
ids → search (bounded by `maxResults`, `app.lusha.max-pages`) → **deduplicate before revealing**
(this is the step that saves the most money) → estimate the reveal cost against
`maxRevealCredits`, refusing with `402 LUSHA_CREDIT_RISK` if it's over budget → reveal in batches
of ≤100. Search retries a 429/5xx; **enrichment is never retried**, because a repeat after an
ambiguous failure could be charged twice.

## Credit warning

- Searching bills **per result returned**. Revealing bills **again, per contact, per field**.
- Leaving `reveal` empty is free of reveal charges and still gives you names, titles, companies.
- **Omitting `reveal` on a raw Lusha enrich call would unlock everything available.** This
  service refuses that outright rather than letting it happen by accident.
- Always set `maxRevealCredits` — the difference between a mistake costing 5 credits and 5,000.
- Every response reports `searchCreditsCharged`, `revealCreditsCharged`, `totalCreditsCharged`.

## curl examples

**Search only, spends no reveal credits**

```bash
curl -s -X POST http://localhost:8081/api/v1/lusha/prospects/export -H 'Content-Type: application/json' -d '{"jobTitles":["CTO","CISO"],"industries":["Cybersecurity"],"maxResults":50}'
```

**Reveal emails, with a hard credit cap**

```bash
curl -s -X POST http://localhost:8081/api/v1/lusha/prospects/export -H 'Content-Type: application/json' -d '{"jobTitles":["CISO"],"industries":["Cybersecurity"],"reveal":["EMAILS"],"deduplicateBy":"COMPANY","maxResults":100,"maxRevealCredits":50}'
```

**Discover valid seniority values (free)**

```bash
curl -s http://localhost:8081/api/v1/lusha/filters/seniority
```

## Getting these prospects into Mailchimp

This service never writes to Mailchimp. After a search, hand the response's `file.filePath` to
`mailchimp-service`'s `POST /api/v1/mailchimp/imports/from-file` — see the
[root README §8](../../README.md#8-the-chained-flow-lusha-search--mailchimp-import) for the full
two-call flow that replaces the old single `lusha-to-mailchimp` endpoint.

## Error shape

Every failure returns the same body — this is `common-core`'s `GlobalExceptionHandler`, shared
with `mailchimp-service`. Branch on `code`, never on `message`.

| `code` | HTTP | Meaning |
|---|---|---|
| `VALIDATION_ERROR` | 400 | Rejected locally. Nothing was called, nothing was charged. |
| `LUSHA_CREDIT_RISK` | 402 | Refused on cost grounds, or Lusha is out of credits. **Never retry.** |
| `RATE_LIMIT_ERROR` | 429 | Lusha throttled us. Wait, then retry unchanged. |
| `AUTHENTICATION_ERROR` | 502 | Lusha rejected the stored credential. |
| `EXTERNAL_API_ERROR` | 502 | Lusha failed. |
| `SECRET_NOT_FOUND` | 503 | Credential missing from the Keychain. |
| `FILE_EXPORT_ERROR` | 500 | The file could not be written. |
| `INTERNAL_ERROR` | 500 | Unexpected local failure. |
