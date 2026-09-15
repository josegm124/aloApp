"""
Embedding service, shared by two callers:
  - knowledge-retrieval-service's HttpQueryEmbeddingProvider (local mode, the pre-existing Finkok
    manual demo) - always query-time, sends {"question": "..."}, no "mode" field. Behavior here is
    byte-for-byte unchanged for this caller: mode defaults to "query", the exact prior behavior.
  - Meeting V1's FunctionUrlEmbeddingProvider (common-meeting), both query-time (asking a question)
    and passage-time (indexing a chunk during ingestion) - sends {"question": "...", "mode": "query"
    or "passage"}.

Reproduces exactly the mechanism verified against the real la-macchina source
(see docs/current-rag-discovery.md): "query: "/"passage: " prefix (mode-dependent),
intfloat/multilingual-e5-base, default sentence-transformers pooling, no manual normalization, no
truncation override.

Stateless by design (text in -> vector out, no session) so it maps directly to
API Gateway + Lambda later without restructuring (see EPCC_PLAN.md section 2).
"""

import os
from typing import Literal

from fastapi import FastAPI
from pydantic import BaseModel
from sentence_transformers import SentenceTransformer

MODEL_NAME = os.environ.get("EMBEDDING_MODEL", "intfloat/multilingual-e5-base")

app = FastAPI(title="embedding-service")
model = SentenceTransformer(MODEL_NAME)


class EmbedRequest(BaseModel):
    question: str
    mode: Literal["query", "passage"] = "query"


class EmbedResponse(BaseModel):
    vector: list[float]
    dimension: int
    model: str


@app.post("/embed", response_model=EmbedResponse)
def embed(request: EmbedRequest) -> EmbedResponse:
    prefix = "query: " if request.mode == "query" else "passage: "
    vector = model.encode(prefix + request.question).tolist()
    return EmbedResponse(vector=vector, dimension=len(vector), model=MODEL_NAME)


@app.get("/health")
def health() -> dict:
    return {"status": "ok", "model": MODEL_NAME}
