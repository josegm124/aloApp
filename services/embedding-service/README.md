# embedding-service

Stateless query-time embedding endpoint (FastAPI + `sentence-transformers`,
`intfloat/multilingual-e5-base`). Turns a question into the same vector shape used by
`knowledge-retrieval-service`'s kNN search against OpenSearch. See `app/main.py` for the exact
mechanism (verified against the real la-macchina source, `docs/current-rag-discovery.md`).

## Local run

```bash
docker compose up -d
```

Builds `Dockerfile`, exposes port 8082. See `docs/local-run.md` for the full local stack
(OpenSearch + this + knowledge-retrieval-service + knowledge-backend).

## AWS Lambda readiness (Fase D, Tarea 11 del plan de desacoplamiento)

This service was already designed statelessly for Lambda (see the docstring in `app/main.py`).
`Dockerfile.lambda` packages it as a Lambda container image, **verified end-to-end locally**
(`docker build` + `docker run` + `curl /health` and `/embed`) - not just written from the AWS docs
without testing. Three real problems were found and fixed along the way:

1. **Base image glibc/wheel mismatch.** `public.ecr.aws/lambda/python:3.11` is Amazon Linux 2
   (glibc 2.26). `pip install -r requirements.txt` has no prebuilt `scikit-learn` wheel for that
   ABI and falls back to building it from source, which then fails outright (`NumPy requires GCC
   >= 9.3`; AL2's `yum` gcc is 7.3.1). Fix: use `public.ecr.aws/lambda/python:3.12` instead
   (Amazon Linux 2023, glibc 2.34) - current manylinux wheels install with no compiler needed.
2. **Model weights not baked into the image.** `app/main.py` loads the model at import time
   (`SentenceTransformer(MODEL_NAME)`); left as-is, a fresh Lambda execution environment would
   download ~1.1GB from HuggingFace Hub on every cold start. `Dockerfile.lambda` pre-downloads the
   weights at `docker build` time (`RUN python -c "... SentenceTransformer(...)"`,
   `HF_HOME=/app/.cache/huggingface`), so they're already on disk when the function starts. This
   is also what makes "does the image fit under Lambda's 10GB container limit, weights included"
   (the plan's own stated risk) something `docker build` checks directly: **verified image size
   is 4.38GB**, comfortably under the limit.
3. **Entrypoint conflict with the AWS Lambda Web Adapter.** The image uses the
   [Lambda Web Adapter](https://github.com/awslabs/aws-lambda-web-adapter) (copied in as a Lambda
   Extension) so the FastAPI/uvicorn app runs completely unmodified - no handler function, no
   Mangum shim. But `public.ecr.aws/lambda/python`'s own `ENTRYPOINT` (`/lambda-entrypoint.sh`, the
   classic Runtime Interface Client) expects a `module.handler` `CMD` and conflicts with that
   model; unmodified, `docker run` fails immediately with `entrypoint requires the handler name to
   be the first argument`. Fix: `ENTRYPOINT []` in `Dockerfile.lambda` to let `CMD`'s `uvicorn ...`
   run directly - the Adapter extension is started by the Lambda Extensions API independently of
   the main process, regardless of base image.

**What was verified locally**: image builds clean; running it as a plain container serves
`GET /health` and `POST /embed` correctly (same responses as `Dockerfile`'s local image); final
image size. **What was NOT verified** (out of scope - no real Lambda deployment in this plan):
actual behavior through the Lambda Runtime API / Lambda Web Adapter's extension-loading path,
which only a real Lambda invocation (or the Lambda Runtime Interface Emulator wired to the
extensions API) can confirm - `docker run` bypasses the Extensions API entirely, so the Adapter
was not exercised as an actual Lambda extension, only the app server underneath it.

Build it:

```bash
docker build -f Dockerfile.lambda -t knowledge-embedding-service:lambda .
```

Actual deployment (pushing to ECR, creating the Lambda function, Function URL/API Gateway wiring)
is out of scope of this plan - see `.claude/EPCC_PLAN_decoupling.md` §5 "Fuera de alcance".
