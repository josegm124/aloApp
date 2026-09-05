# mailchimp-service

A **100% local, backend-only** Spring Boot service that downloads Mailchimp campaign statistics
and loads contacts files into Mailchimp audiences. Part of the [aloApp](../../README.md)
monorepo — see the root README for how this fits together with `lusha-service`.

It is designed to be driven by an **LLM/MCP client** (see [`mcp/mailchimp-mcp`](../../mcp/mailchimp-mcp)),
not by a human clicking buttons. No frontend, no database, no LLM inside this service — just
deterministic HTTP operations with an OpenAPI contract written for a model to read.

**Everything here is free.** Mailchimp does not charge per API call, and this service never
contacts Lusha or any other provider.

## Running it

```bash
java -jar target/mailchimp-service-1.0.0.jar
```

Listens on `http://localhost:8080`.

```bash
curl -s http://localhost:8080/api/v1/system/health
```

## Secrets

Registered in the macOS Keychain under service `prospect-automation` (shared with
`lusha-service`; see the [root README §5](../../README.md#5-registering-secrets-in-the-macos-keychain)):

```bash
security add-generic-password -s prospect-automation-mailchimp-clave-apy -w   # Mailchimp API key
security add-generic-password -s prospect-automation-mailchimp-api-key -w    # data-centre prefix, optional
```

`GET /api/v1/system/configuration` reports whether both are registered, without ever returning a
value.

## Endpoints

| Method | Path | Cost | Purpose |
|---|---|---|---|
| `GET` | `/api/v1/system/health` | free | Is the backend up? |
| `GET` | `/api/v1/system/configuration` | free | Are Mailchimp credentials registered? |
| `POST` | `/api/v1/mailchimp/exports/campaigns` | free | Export all campaigns |
| `POST` | `/api/v1/mailchimp/exports/campaigns/{campaignId}` | free | Export one campaign |
| `GET` | `/api/v1/mailchimp/automations` | free | List automation/journey workflows |
| `GET` | `/api/v1/mailchimp/automations/{workflowId}/emails` | free | List emails inside a workflow |
| `GET` | `/api/v1/mailchimp/automations/search` | free | Find a workflow/email by name |
| `POST` | `/api/v1/mailchimp/exports/automations/{workflowId}/emails/{emailId}` | free | Export one automation email |
| `POST` | `/api/v1/mailchimp/imports/from-file` | free | Load a contacts file into an audience + draft campaign |

Interactive docs: <http://localhost:8080/swagger-ui.html> · Machine-readable:
<http://localhost:8080/v3/api-docs>

### `POST /api/v1/mailchimp/imports/from-file`

Reads a prospect `.xlsx` file already on disk — typically one written by `lusha-service`'s
`POST /api/v1/lusha/prospects/export` — and loads it into a Mailchimp audience, creating that
audience and an empty draft campaign if they don't already exist by the given names. **This
never contacts Lusha or any other provider**; the file must already exist, under this service's
configured Lusha export subdirectory.

This is the Mailchimp-side half of what used to be a single combined `lusha-to-mailchimp`
endpoint — see the [root README §8](../../README.md#8-the-chained-flow-lusha-search--mailchimp-import)
for the full two-call flow.

```bash
curl -s -X POST http://localhost:8080/api/v1/mailchimp/imports/from-file \
  -H 'Content-Type: application/json' \
  -d '{"filePath":"/Users/you/Downloads/prospect-automation/lusha/lusha_prospects_2026-08-19T102005.xlsx","audienceName":"CISO Prospects","campaignName":"August outreach"}'
```

`audienceName` is matched case-insensitively; a match is reused, no match creates one. Creating a
brand-new audience requires `app.mailchimp.audience-defaults` (postal address, permission
reminder, campaign defaults) to be filled in under `application.yml` first — left blank by
default, so this fails fast with `CONFIGURATION_ERROR` rather than sending Mailchimp an
incomplete address. Importing into an *existing* audience never touches this configuration.

## curl examples

**All campaigns, no duplicate emails**

```bash
curl -s -X POST http://localhost:8080/api/v1/mailchimp/exports/campaigns -H 'Content-Type: application/json' -d '{"deduplicateBy":"EMAIL"}'
```

**One campaign**

```bash
curl -s -X POST http://localhost:8080/api/v1/mailchimp/exports/campaigns/abc123def4 -H 'Content-Type: application/json' -d '{}'
```

## The scheduler

`MailchimpDailyExportJob` runs the same `ExportMailchimpCampaignsUseCase` the HTTP endpoint uses.
Default: every day at **07:00 America/Mexico_City**, exporting all sent campaigns.

```yaml
app:
  scheduler:
    mailchimp:
      enabled: true
      cron: "0 0 7 * * *"
      zone: America/Mexico_City
      deduplicate-by: NONE
```

`enabled: false` removes the bean entirely rather than leaving a job that quietly does nothing.

## Error shape

Every failure returns the same body — this is `common-core`'s `GlobalExceptionHandler`, shared
with `lusha-service`. Branch on `code`, never on `message`.

| `code` | HTTP | Meaning |
|---|---|---|
| `VALIDATION_ERROR` | 400 | Rejected locally. Nothing was called. |
| `CAMPAIGN_NOT_FOUND` / `AUDIENCE_NOT_FOUND` / `AUTOMATION_NOT_FOUND` | 404 | No such resource. |
| `RATE_LIMIT_ERROR` | 429 | Mailchimp throttled us. Wait, then retry unchanged. |
| `AUTHENTICATION_ERROR` | 502 | Mailchimp rejected the stored credential. |
| `EXTERNAL_API_ERROR` | 502 | Mailchimp failed. |
| `SECRET_NOT_FOUND` | 503 | Credential missing from the Keychain. |
| `CONFIGURATION_ERROR` | 500 | `app.mailchimp.audience-defaults` unset while creating a new audience. |
| `FILE_EXPORT_ERROR` | 500 | The file could not be written. |
| `INTERNAL_ERROR` | 500 | Unexpected local failure. |

## Design note: the operational tuning history

`application.yml`'s `app.mailchimp.max-concurrent-campaign-exports` was lowered from 8 to 4 after
production evidence (73% HTTP 503 rate from Mailchimp at 8-wide concurrency on a ~300-campaign
export), with an explicit "not yet re-tested at 4" caveat carried over from before this split —
worth checking before assuming 4 is final if touching this code.
