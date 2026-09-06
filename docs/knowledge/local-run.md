# Running Meeting Knowledge Assistant locally

Five things run for the full flow: OpenSearch, the embedding sidecar, knowledge-retrieval-service,
the Spring Boot backend, and the web app. This doc gives exact commands, in order, plus how to
verify each step before moving to the next.

## Prerequisites

- Docker + Docker Compose
- JDK 21 (`java -version`)
- Maven (bundled `mvn` wrapper not used here — install Maven, or adjust commands to `./mvnw` if you add one)
- Node.js 18+ / npm
- A copy of the `la-macchinna` repo (the OpenSearch data export — see `docs/current-rag-discovery.md`), cloned as a sibling directory, e.g. `~/Desktop/la-macchinna`

## 1. Configure environment variables

```bash
cp .env.example .env
```

Edit `.env` and fill in:
- `OPENSEARCH_PASSWORD` — pick any value; it also needs to match what you use to start OpenSearch in step 2 (`OPENSEARCH_INITIAL_ADMIN_PASSWORD`).
- `LLM_API_KEY` — an Anthropic API key from [console.anthropic.com](https://console.anthropic.com) (**not** the claude.ai subscription — a separate, pay-per-use key). Leave `LLM_PROVIDER=fake` and this blank if you just want to exercise the pipeline without spending on real LLM calls; the `FakeLlmClient` returns a deterministic "Context received: N chunks" answer so you can still verify retrieval end-to-end.

`.env` is gitignored — never commit it.

## 2. Start OpenSearch and restore the index

In the sibling `la-macchinna` repo:

```bash
cd ../la-macchinna
OPENSEARCH_INITIAL_ADMIN_PASSWORD='<same password as .env>' docker compose up -d
# wait ~30-90s for OpenSearch to finish starting
OPENSEARCH_PASSWORD='<same password>' python3 restore.py
curl -s -k -u "admin:<same password>" "https://localhost:9200/finkok-manual/_count"
# should report {"count":467,...}
```

## 3. Start the embedding sidecar

```bash
cd embedding-service
docker compose up -d
# first run downloads the model (~1GB) - can take a couple of minutes
curl -s http://localhost:8082/health
# should report {"status":"ok","model":"intfloat/multilingual-e5-base"}
```

## 4. Start knowledge-retrieval-service

```bash
cd services/knowledge-retrieval-service
OPENSEARCH_PASSWORD='<same password as .env>' mvn spring-boot:run
```

Verify (in another terminal):
```bash
curl -s -X POST http://localhost:8081/tools/search_knowledge \
  -H "Content-Type: application/json" \
  -d '{"question":"¿Qué cabeceras requiere el login?"}'
```
Should return `chunks` with real content from `finkok-manual`.

## 5. Start the backend

```bash
cd services/knowledge-backend
set -a; source ../../.env; set +a
mvn spring-boot:run
```

Verify:
```bash
curl -s -X POST http://localhost:8080/api/questions \
  -H "Content-Type: application/json" \
  -d '{"question":"¿Qué cabeceras requiere el login?"}'
```
Should return `{"answer": "..."}` grounded in the retrieved chunks (or `"Context received: N chunks"` if `LLM_PROVIDER=fake`).

## 6. Start the web app

```bash
cd web/knowledge-web-app
npm install   # first time only
npm run dev
```

Open `http://localhost:5173`. Type a question and press Enter (or click Ask), **or** hold the
🎤 button, speak, and release — either way the answer streams in as it's generated.

Voice input requires **Chrome or Edge** (the Web Speech API isn't implemented elsewhere - the mic
button doesn't render in unsupported browsers, typed input still works everywhere) and mic
permission when the browser's own prompt appears. Speech is sent to Google's servers for
recognition (how Chrome's implementation works) - this is a placeholder choice, not the final
one; see `web/knowledge-web-app/src/speech/SpeechToTextProvider.ts` if you want to swap in a different provider
later.

## Stopping everything

```bash
# Ctrl+C each mvn spring-boot:run and npm run dev process
cd embedding-service && docker compose down   # keep 'down' vs 'stop' in mind: down removes the container, stop just pauses it
cd ../la-macchinna && docker compose down     # WARNING: this drops the restored index - rerun restore.py next time
```

To just pause without losing the restored index: `docker stop opensearch-node embedding-service` instead of `down`, then `docker start` to resume.

## Backend test suite

```bash
cd services/knowledge-backend
mvn test                                                    # fast, no infra needed (default suite)
mvn test -Dtest=QuestionControllerLiveIntegrationTest        # needs steps 2-4 running
mvn test -Dtest=QuestionControllerAnthropicLiveIntegrationTest  # needs steps 2-4 + a real LLM_API_KEY
mvn test -Dtest=QuestionControllerStreamLiveIntegrationTest  # needs steps 2-4 running
```

## Web app test suite

```bash
cd web/knowledge-web-app
npm test   # vitest, no infra or microphone needed - fake SpeechToTextProvider doubles cover the voice logic
```

## Troubleshooting

- **`mvn spring-boot:run` uses the wrong Java version**: this project targets Java 21. If your default `java -version` shows something else, set `JAVA_HOME` to a JDK 21 install before running Maven.
- **knowledge-retrieval-service or backend hangs / errors talking to a dependency**: check `docker ps` — both `opensearch-node` and `embedding-service` need to show `Up`. A stopped OpenSearch or embedding-service produces a controlled `503` from the backend within ~150ms, not a hang (see `docs/latency-report.md` and the resiliency notes in `.claude/epcc-progress.md` Session 13).
- **CORS error in the browser console**: `WEB_APP_ORIGIN` (backend) must match the URL the web app is actually served from (default `http://localhost:5173`).
- **No mic button visible**: the browser doesn't implement `SpeechRecognition`/`webkitSpeechRecognition` - use Chrome or Edge. Typed input still works.
- **"No se pudo acceder al micrófono"**: mic permission was denied - check the browser's site settings for `localhost:5173` and allow the microphone, then reload.
