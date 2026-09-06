"""
Query-time embedding service for the Meeting Knowledge Assistant MCP.

Reproduces exactly the mechanism verified against the real la-macchina source
(see docs/current-rag-discovery.md): "query: " prefix, intfloat/multilingual-e5-base,
default sentence-transformers pooling, no manual normalization, no truncation override.

Stateless by design (text in -> vector out, no session) so it maps directly to
API Gateway + Lambda later without restructuring (see EPCC_PLAN.md section 2).
"""

import os

from fastapi import FastAPI
from pydantic import BaseModel
from sentence_transformers import SentenceTransformer

MODEL_NAME = os.environ.get("EMBEDDING_MODEL", "intfloat/multilingual-e5-base")

app = FastAPI(title="embedding-service")
model = SentenceTransformer(MODEL_NAME)


class EmbedRequest(BaseModel):
    question: str


class EmbedResponse(BaseModel):
    vector: list[float]
    dimension: int
    model: str


@app.post("/embed", response_model=EmbedResponse)
def embed(request: EmbedRequest) -> EmbedResponse:
    vector = model.encode("query: " + request.question).tolist()
    return EmbedResponse(vector=vector, dimension=len(vector), model=MODEL_NAME)


@app.get("/health")
def health() -> dict:
    return {"status": "ok", "model": MODEL_NAME}
