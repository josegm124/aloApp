# Amazon OpenSearch Serverless (AWS) — findings from Meeting V1 Stage 3

Live-confirmed facts about the real AWS OpenSearch Serverless VECTORSEARCH collection backing
Meeting V1's tenant-isolated retrieval (`common/common-meeting/.../OpenSearchServerlessVectorIndexRepository.java`),
gathered while debugging why ingestion/retrieval/delete each silently produced no usable data
despite returning HTTP 200. Distinct from `current-rag-discovery.md`, which documents the
pre-existing local-Docker OpenSearch setup behind `knowledge-retrieval-service` — that is a
different, non-serverless deployment with different behavior. Everything below is specific to
AWS's managed serverless product and applies to any future code in this repo that talks to it.

## 1. Filtered k-NN queries must nest the filter inside `knn`, not beside it

A `bool` query with `knn` as a `must` clause and the tenant filter as a sibling `bool.filter` —
the shape a managed (non-serverless) OpenSearch cluster accepts as an ordinary post-filter — gets
a `200` response with `hits.total.value=0` on AOSS, with no error to explain why:

```json
// Rejected silently (0 hits) on AOSS vector search collections:
{"query": {"bool": {"must": [{"knn": {"embedding": {"vector": [...], "k": 5}}}],
                     "filter": [{"term": {"userId": "..."}}]}}}

// Works — the ONE shape AWS's own doc shows as a worked example:
{"query": {"knn": {"embedding": {"vector": [...], "k": 5,
                                  "filter": {"term": {"userId": "..."}}}}}}
```

Source: [`serverless-vector-search.html`, "Filtered search"](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/serverless-vector-search.html#serverless-vector-filter) —
its one worked filtered-search example uses the nested shape; there is no sibling-`bool.filter`
example anywhere on that page. The nested filter is still a strict, non-relaxable constraint on
the k-NN engine's candidate set (narrows, never widens) — tenant isolation is exactly as strong
with this shape as with the sibling-bool one.

## 2. A `200` from `POST /{index}/_bulk` does not mean any document inside it was indexed

The bulk API's transport-level response can be `200` with the top-level `"errors": true` and
every individual item rejected — this must be checked explicitly
(`OpenSearchServerlessVectorIndexRepository.requireNoBulkItemFailures`). AOSS itself even counts
such a request as a successful `IngestionRequestSuccess` in its own CloudWatch metrics; only
`SearchableDocuments`/`StorageUsedInS3` reveal that nothing was actually stored.

The specific per-item failure that triggered this investigation: **VECTORSEARCH collections
reject any bulk `index`/`create` action that specifies a caller-supplied `_id`**:

```json
{"errors": true, "items": [{"index": {"status": 400,
  "error": {"type": "illegal_argument_exception",
            "reason": "Document ID is not supported in create/index operation request"}}}]}
```

Confirmed against AWS's own [supported-operations reference](https://docs.aws.amazon.com/opensearch-service/latest/developerguide/serverless-genref.html#serverless-operations):
under `aoss:WriteDocument`, `PUT <index>/_doc/<id>` and `PUT <index>/_create/<id>` are listed
**"for search collection types only"** — i.e. not for VECTORSEARCH. Only OpenSearch-generated
`_id`s are accepted for vector search collections. Fix: never set `_id` in bulk `index` metadata;
keep the application's own chunk id as a normal `_source` field (`chunkId`) instead of trying to
reuse it as OpenSearch's own document identity. `search()`'s result mapping reads `chunkId` from
`_source`, not from `hit._id`, accordingly.

## 3. `_delete_by_query` is not supported at all

Every call returned `404` with an empty body. It is genuinely absent from every permission's
operation list in the same AWS reference above — not just unsupported for one collection type.
The only supported deletion paths (both under `aoss:WriteDocument`) are `DELETE <index>/_doc/<id>`
and a bulk `"delete"` action. Since this class does not control OpenSearch's own `_id` (see #2),
`deleteByDocument()` is a two-step search-then-bulk-delete: `_search` for the matching chunks
(`userId`+`documentId` term filter, mandatory — never `documentId` alone, so a caller can never
cause another tenant's chunks to be found or deleted), then a bulk `delete` action per real `_id`
found, validated the same way as `index()`'s bulk write (`requireNoBulkItemFailures`).

## Other confirmed AOSS behaviors relevant to this codebase

- **Refresh interval**: Classic vector search collections need up to ~60s after a successful
  write before `_search` reliably returns it — a legitimate, expected delay, not a bug. Retrying
  after that window resolved every case observed where a just-ingested chunk briefly returned
  zero hits.
- **`_shards: {"total": 0, ...}`** on every `_search`/`GET` response is normal AOSS behavior (the
  serverless architecture has no client-visible shard concept) — not itself a sign of failure.
- **CloudWatch namespace `AWS/AOSS`**: `SearchableDocuments`, `StorageUsedInS3`,
  `IngestionRequestSuccess`/`Errors`, `4xx`/`5xx` (dimensioned by `CollectionName`+`CollectionId`
  [+`IndexName`+`IndexId` for the per-index metrics]) are genuinely useful, IAM-only (no data
  access policy needed) ways to verify actual index state without a data-plane call — used
  throughout this investigation to distinguish "the write request succeeded" from "the data is
  actually there."
- **Control-plane `opensearchserverless get-index`** (`GetIndex`/`CreateIndex`/`UpdateIndex`/
  `DeleteIndex` CLI commands) exists but is gated by the same OpenSearch **data access policy**
  as data-plane calls, not by IAM alone — a principal with full `AdministratorAccess` still gets
  `AccessDeniedException` if it is not a data-access-policy principal for that collection/index.
