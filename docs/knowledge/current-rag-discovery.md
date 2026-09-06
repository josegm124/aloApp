# Current RAG Discovery

Observed facts only, gathered during EPCC EXPLORE (2026-09-02). No opinions or recommendations — those live in `EPCC_PLAN.md`.

## OpenSearch

- **Runtime**: Docker container `opensearch-node`, image `opensearchproject/opensearch:latest`, single-node (`discovery.type=single-node`), started via `~/Desktop/la-macchinna/docker-compose.yml`.
- **Host/port**: `https://localhost:9200` (REST/query), `9600` (performance analyzer). No neural-search/ML plugin endpoints configured.
- **Auth**: HTTPS with basic auth, user `admin`. Password set via `OPENSEARCH_INITIAL_ADMIN_PASSWORD` (container init) / `OPENSEARCH_PASSWORD` (client calls), stored in `~/Desktop/la-macchinna/.env` (gitignored, not committed).
- **Index name**: `finkok-manual`. No aliases observed.
- **Index settings**: `"knn": true`, `number_of_shards: 1`, `number_of_replicas: 1`.
- **Mapping** (from `~/Desktop/la-macchinna/data/index_config.json`):
  - `embedding`: `knn_vector`, dimension `768`, method `{engine: faiss, name: hnsw, space_type: cosinesimil}`.
  - `text`: `text` — chunk body.
  - `section_title`: `keyword`. `section_path`: `text`. `parent_section`, `prev_chunk_id`, `next_chunk_id`: `text` with `.keyword` subfield.
  - `source_file`, `source_category`: `keyword`.
  - `chunk_index`, `page_range`, `word_count`: `integer`.
- **Current document count**: 467 (restored this session from `~/Desktop/la-macchinna/data/documents.ndjson`, verified via `GET /finkok-manual/_count`).
- **Sample document fields observed**: `source_file` (e.g. `"Manual de Integración_APIS-FKNET.pdf"`), `source_category` (observed value: `"proveedor"`), `chunk_index`, `section_title`, `section_path`, `parent_section` (nullable), `prev_chunk_id`/`next_chunk_id` (nullable, chunk-id strings), `page_range` (`[start, end]`), `text`, `word_count`, `embedding` (768 floats).

## Embeddings

- **Where the query is converted to a vector today**: outside OpenSearch, in Python, via `search_test.py` (part of the original `la-macchina` project — source not present in this workspace or in `~/Desktop/la-macchinna`, which is a data-only export; confirmed by reading the actual `load.py`/`search_test.py` source through a separate session with access to that code).
- **Model**: `intfloat/multilingual-e5-base`, loaded via `sentence-transformers`'s `SentenceTransformer(MODEL_NAME)`. Dimension 768 matches the index mapping.
- **Indexing-time text template** (`load.py`): `"passage: " + section_path + " — " + text`.
- **Query-time text template** (`search_test.py`): `"query: " + query`. No other text is prepended or appended.
- **Pooling**: none overridden in code — uses the model's own published default (mean pooling, per the model's HuggingFace config).
- **Normalization**: none applied manually, before or after encoding. The index's `cosinesimil` space type handles vector magnitude at query time.
- **Truncation**: no explicit `max_seq_length` set in either script — relies on the tokenizer's built-in default.
- **No model/version pin observed beyond the HuggingFace model id** `intfloat/multilingual-e5-base` (no explicit revision/commit hash recorded in either script, per what was reported).

## Current RAG retrieval path (terminal/`search_test.py`)

```
question
  ↓ "query: " + question
  ↓ SentenceTransformer("intfloat/multilingual-e5-base").encode(...)
  ↓ vector (768-dim)
  ↓ OpenSearch: POST /finkok-manual/_search
      {"size": k, "query": {"knn": {"embedding": {"vector": vector, "k": k}}}}
  ↓ top-k hits, unmodified
chunks
```

- **`k`**: default `3` (the `search()` function's default parameter in `search_test.py`, used in all its test queries).
- **`min_score`/threshold**: none. All `k` results are returned regardless of score.
- **Filters**: none. Search runs over the whole index; `search_test.py` only prints `source_category` for display, never uses it to filter.
- **Query shape**: pure `knn` query, not wrapped in `bool`/`filter`/`script_score`.
- **Chunk-window expansion**: not implemented. `prev_chunk_id`/`next_chunk_id`/`parent_section` exist on every document but `search_test.py` never reads them to stitch neighboring chunks — it returns the raw top-k hits as-is.
- **Response generation**: out of scope for this discovery — `search_test.py` only retrieves chunks, it does not call a generative LLM. (Confirmed consistent with the target architecture's separation of retrieval from generation.)

## Gate 0 — answered

| Question | Answer |
|---|---|
| ¿Cómo se genera el query embedding? | `"query: " + question` → `SentenceTransformer("intfloat/multilingual-e5-base").encode(...)`, no normalization, no truncation override, default mean pooling. |
| ¿Qué índice se consulta? | `finkok-manual`. |
| ¿Qué campos se recuperan? | `text`, `section_title`, `section_path`, `parent_section`, `prev_chunk_id`, `next_chunk_id`, `source_file`, `source_category`, `chunk_index`, `page_range`, `word_count`, `embedding`. |
| ¿Cómo se hace la búsqueda semántica? | Pure `knn` query against the `embedding` field (`faiss`/`hnsw`/`cosinesimil`), `k=3`, no threshold, no filters. |
| ¿Cómo se autentica OpenSearch? | HTTPS basic auth, user `admin`, password from `.env` (not committed). |

Gate 0 passed — all five required answers are backed by direct inspection of the index mapping and the real `load.py`/`search_test.py` source, not assumptions.
