# knowledge-backend

Spring Boot orchestration layer: `QuestionController` -> `KnowledgeEngine`
(`DefaultKnowledgeEngine`/`StreamingKnowledgeEngine`) -> `McpKnowledgeRetriever` (HTTP client
against `knowledge-retrieval-service`) + `RealPromptBuilder` + `AnthropicLlmClient`. Never talks
to OpenSearch directly (see `docs/contracts.md`).

## Endpoints

- `POST /api/questions` - full answer returned in one response.
- `POST /api/questions/stream` - Server-Sent Events (`start` -> `delta`* -> `done`), so the answer
  appears word-by-word in `web-app`. Implemented with Spring's `SseEmitter`
  (`QuestionController`), work done on a dedicated thread per request.

## AWS Lambda readiness (Fase D, Tarea 10 del plan de desacoplamiento)

`POST /api/questions/stream` is **incompatible with the classic API Gateway + Lambda proxy
model**: that integration buffers the full Lambda response before returning it to the client, so
a real SSE stream (partial output as the LLM generates it) can't reach the browser through it.

**Decision (chosen by the project owner, not assumed)**: Option A -
[Lambda Function URLs](https://docs.aws.amazon.com/lambda/latest/dg/urls-invocation.html) with
`InvokeMode: RESPONSE_STREAM` for the streaming path; the rest of the API can still go through
API Gateway's classic proxy integration. The two options considered and not chosen:

- Option B - move all of `knowledge-backend` off Lambda onto a traditional server (ECS/Fargate or
  a VM), leaving Lambda only for `embedding-service` and `knowledge-retrieval-service`.
- Option C - drop streaming entirely (full-response UX regression) so the whole API can use the
  classic Lambda + API Gateway model with no special case.

**Design note for whoever does the actual deployment** (out of scope of this plan - see
`.claude/EPCC_PLAN_decoupling.md` §5): a `RESPONSE_STREAM` Function URL is not
streaming-endpoints-only - a single Lambda function with `InvokeMode: RESPONSE_STREAM` can serve
both a normal buffered JSON response (`/api/questions`) *and* a genuinely streamed one
(`/api/questions/stream`) from the same deployment, since streaming is opt-in per response inside
the handler rather than a fixed property of the whole function. That would mean **one** Function
URL fronting all of `knowledge-backend` (Spring's own `DispatcherServlet` still does the internal
routing, unchanged), rather than splitting the service across a Function URL and API Gateway as
two separate deployment mechanisms. Worth weighing against the originally-considered split at
deployment time - not decided here since actual deployment is out of scope of this plan.

## Secrets

`LLM_API_KEY`, forwarded straight from the environment via `@Value("${mka.llm.api-key}")`
(`application.yml`) - not yet wired through the `SecretSource` extension point added in
`common-knowledge` (Fase D, Tarea 12); see that module's Javadoc for what a Lambda-friendly
implementation would need.
