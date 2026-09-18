# common-creative-direction

Domain model, catalog, and use case for the **Creative Direction / Visual Prompt Gate** - the second
of the two final new products added to aloApp V1 before the freeze. Its one use case is a Spring
`@Service` bean (same convention `common-lusha`/`common-gcp-terraform` already established),
composed by `services/creative-direction-service`'s Lambda handler together with `common-platform`'s
entitlement/usage/audit layer. See the root [`CLAUDE.md`](../../CLAUDE.md) for how this fits into
the wider SaaS platform, and
[`mcp/creative-direction-mcp/README.md`](../../mcp/creative-direction-mcp/README.md) for the
LLM-facing tool contract.

## Package layout

- `domain` - `Sector` (`CYBERSECURITY`/`HEALTH`/`ART_CULTURE`, closed V1 set), `Channel`
  (`LINKEDIN`/`INSTAGRAM`/`WEB`), `AssetType` (`STATIC_IMAGE`/`CAROUSEL`), `UserExplicitChoices`
  (colors/fonts/style/other - echoed back verbatim, never validated or reinterpreted),
  `CreativeSectorPrinciples` (one sector's catalog entry), `CreativeCatalog` (loads
  `creative-sectors-catalog.json` from the classpath via Jackson).
- `application` - `GetCreativeFrameworkUseCase` (the one use case), its command/result records,
  and two small fixed registries: `ChannelCreativeModifiers` and `AssetTypeCreativeModifiers` (see
  below for why these are plain in-code maps rather than a second JSON catalog).

## Why sectors are a closed enum, not an open/gracefully-degrading catalog

Unlike `common-gcp-terraform`'s `GcpServiceCatalog` (which must gracefully handle a caller naming a
service outside its list, since real GCP infrastructure requests can ask for anything), the three
V1 sectors are the product spec's own confirmed, closed set. An unrecognized `sector` value fails
Jackson deserialization before `GetCreativeFrameworkUseCase` ever runs, mapped to a plain
`VALIDATION_ERROR` by the Lambda handler - there is no `UNSUPPORTED_SECTOR` graceful-degradation
path, because V1 doesn't need one for a 3-value closed set.

## The two hard rules `GetCreativeFrameworkUseCase` is built around

1. **The user's explicit choice always wins.** `UserExplicitChoices` is echoed back verbatim as
   `userChoicesToPreserve` - the use case never inspects, validates, or merges it into
   `recommendedFramework`. `recommendedFramework` is always the full sector+channel+assetType
   catalog framework, regardless of what the user already gave; applying priority between the two
   is the calling LLM's job, by design (see the use case's own javadoc for the reasoning).
2. **A brand mentioned in content is not a visual-identity instruction.** `contentIntent` is never
   read by the use case at all - there is no code path from free-text content to the catalog, which
   is the actual mechanism (not just a documented rule) that keeps a brand name in the user's
   message from leaking into the returned palette/typography/tone.

## Catalog schema (`src/main/resources/creative-sectors-catalog.json`)

```json
{
  "catalogVersion": "v1",
  "sectors": [
    {
      "sector": "CYBERSECURITY",
      "primaryPalette": ["..."],
      "secondaryPalette": ["..."],
      "accentOptions": ["..."],
      "typographyDirections": ["..."],
      "composition": ["..."],
      "visualDensity": "MEDIUM",
      "backgroundTreatment": ["..."],
      "imageDirection": ["..."],
      "tone": ["..."],
      "spacing": ["..."],
      "contrast": ["..."],
      "hardRules": ["..."],
      "softRecommendations": ["..."]
    }
  ]
}
```

Every field is an abstract, general design principle (a palette direction, a compositional idea, a
tonal note) - never a specific existing brand's visual identity, per the product spec's own explicit
"no copiar marcas especificas" rule. `CreativeCatalogTest` includes a cheap regression tripwire
against the most obvious mistake (a real company name appearing in the catalog).

## Adding a new sector

1. Add an entry under `sectors` in `creative-sectors-catalog.json` with all thirteen fields
   populated with abstract principles for that sector (see the schema above). No code change
   required for a straight addition.
2. Add the new constant to the `Sector` enum.
3. Extend `CreativeCatalogTest`/`GetCreativeFrameworkUseCaseTest` to cover the new sector (at
   minimum: it loads, and its framework/hardRules reflect its own catalog entry).

## Why channels/asset types are plain in-code registries, not a second JSON catalog

The product spec only asks for sector extensibility ("como anadir un nuevo sector creativo") - not
channel extensibility. `LINKEDIN`/`INSTAGRAM`/`WEB` and `STATIC_IMAGE`/`CAROUSEL` are a closed,
stable V1 set, so their small composition/tone/hard-rule modifiers live in
`ChannelCreativeModifiers`/`AssetTypeCreativeModifiers` as plain `Map`s rather than a second
data-driven catalog file - deliberately not building extensibility machinery the spec didn't ask
for.

## Statelessness

The use case, `CreativeCatalog`, and both modifier registries hold no per-user or per-request
state - every call is a pure function of its command/catalog. No database, no cache, no file
writes, no image ever touches this module.
