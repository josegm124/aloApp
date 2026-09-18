# common-gcp-terraform

Domain model, catalog, and use cases for the **GCP Terraform Infrastructure Gate** - one of the two
final new products added to aloApp V1 before the freeze. Provider-agnostic in the "no AWS SDK, no
Spring MVC" sense used elsewhere in this repo, but not framework-free: its two use cases are Spring
`@Service` beans (same convention `common-lusha`'s `SearchContactsUseCase` already established),
composed by `services/gcp-terraform-service`'s Lambda handlers together with `common-platform`'s
entitlement/usage/audit layer. See the root [`CLAUDE.md`](../../CLAUDE.md) for how this fits into
the wider SaaS platform, and [`mcp/gcp-terraform-mcp/README.md`](../../mcp/gcp-terraform-mcp/README.md)
for the LLM-facing tool contract and conversational flow this module's use cases back.

## Package layout

- `domain` - the catalog itself: `RequirementClassification` (`REQUIRED`/`RECOMMENDED`/`DERIVABLE`),
  `RequirementField`, `GcpServiceDefinition`, and `GcpServiceCatalog` (loads
  `gcp-services-catalog.json` from the classpath via Jackson - record deserialization, no
  `@JsonCreator` needed, relying on the Spring Boot parent POM's `-parameters` javac flag).
- `application` - the two use cases and their command/result records:
  - `ValidateGcpInfrastructureRequestUseCase` - completeness. The backend's own "principio
    central": it decides whether enough has been confirmed to generate Terraform, never the LLM.
  - `ValidateGeneratedTerraformUseCase` - the final structural gate before delivering `.tf` files.
    Does not trust an LLM-supplied "I checked, it's fine" claim - re-derives completeness
    independently and does its own lightweight brace-balance / expected-resource-block checks. This
    is deliberately not a real HCL parser or a `terraform validate` call - no new heavy dependency,
    no Terraform binary invocation - so it catches truncation/missing-resource/missing-required-field
    problems, not full HCL grammar or provider-specific attribute correctness. A known, documented
    V1 limitation, not claimed to be more than it is.

## `RequirementClassification` contract

| Classification | Behavior |
|---|---|
| `REQUIRED` | Blocks completeness (`ValidationStatus.INCOMPLETE`, `nextAction: ASK_USER`) until a key for it exists in `confirmedValues`. Never inferred, never defaulted. |
| `RECOMMENDED` | Does not block `READY`, but surfaces as `openRecommended` and sets `nextAction: CONFIRM_RECOMMENDED` until either a real value or an explicit "skip" decision is recorded under its key. There is no separate "explicitly declined" sentinel in V1 - any key present, any value, counts as addressed. |
| `DERIVABLE` | Never asked. Computed by `GcpDerivationRules` from other already-confirmed values (e.g. `network.subnet_region` from `common.region`). If its inputs aren't confirmed yet, it's simply absent from `derived` - not an error, not a block. |

## Catalog schema (`src/main/resources/gcp-services-catalog.json`)

```json
{
  "catalogVersion": "v1",
  "commonRequirements": [ /* RequirementField[], shared by every service */ ],
  "services": [
    {
      "id": "storage.bucket",
      "category": "storage",
      "label": "Cloud Storage Bucket",
      "description": "...",
      "terraformResourceTypes": ["google_storage_bucket"],
      "requirements": [ /* RequirementField[], this service's own checklist */ ]
    }
  ]
}
```

Each `RequirementField`:

```json
{
  "id": "storage.bucket_name",
  "label": "Bucket name",
  "reason": "Globally unique GCS bucket name.",
  "expectedType": "string",
  "example": "acme-prod-assets",
  "whereToFindIt": ["Ask the user, or propose one from naming_prefix + purpose."],
  "classification": "REQUIRED"
}
```

## Adding a new GCP service

1. Add an entry under `services` in `gcp-services-catalog.json` with a unique `id`
   (`"<category>.<name>"`, matching the existing dotted convention), its `terraformResourceTypes`,
   and a `requirements` list covering at minimum the fields a real Terraform resource of that type
   needs. No code change required for a straight addition - `GcpServiceCatalog` loads it at
   classpath-resource read time.
2. If any of its fields are `DERIVABLE`, add a computation rule to `GcpDerivationRules.RULES` (a
   `Map<String, Function<Map<String, Object>, Object>>`, package-private to `application`) keyed by
   the field's `id`.
3. Add/extend a test in `GcpServiceCatalogTest` confirming the new service loads and
   `isSupported(...)` returns `true`, and in `ValidateGcpInfrastructureRequestUseCaseTest` /
   `ValidateGeneratedTerraformUseCaseTest` if its requirements exercise any new completeness/
   validation path.

The V1 catalog ships 11 services across every priority category the product spec's own "Alcance V1"
section names - networking (VPC, subnet, firewall rule, static/external IP reservation, load
balancing), DNS, storage, compute, database, IAM, and monitoring/logging - deliberately not
exhaustive coverage of GCP, per the product's own "no intentar cubrir el 100%" instruction. An
earlier V1 pass shipped only 7 services and omitted static IP/DNS/load balancing/logging-monitoring
entirely; found on review and closed 2026-09-18 (see `epcc-progress.md`'s corresponding entry).

## Statelessness

Neither use case, nor `GcpServiceCatalog`, holds any per-user or per-request state - every call is a
pure function of its command/catalog. No database, no cache, no file writes. This is what lets
`services/gcp-terraform-service`'s Lambda handlers skip the per-user secret/integration lookups every
other product's handlers need (see that service's Lambda handlers' javadoc).
