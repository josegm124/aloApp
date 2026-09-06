# knowledge-retrieval-service

Retrieval over OpenSearch: `SearchKnowledgeController` (temporary REST transport, see
"Not a real MCP server" below) -> `SearchKnowledgeTool` -> `KnowledgeSearchService` ->
`HttpQueryEmbeddingProvider` (calls `embedding-service`) + `OpenSearchRepository` /
`OpenSearchKnnRepository` (native `knn` query over HTTP).

Renamed from `mcp-knowledge-server` (Fase B del plan de desacoplamiento,
`.claude/EPCC_PLAN_decoupling.md`) because it never spoke the MCP protocol - it's a plain
`@RestController` exposing the frozen `POST /tools/search_knowledge` contract
(`docs/contracts.md`). The real MCP adapter is [`mcp/knowledge-mcp`](../../mcp/knowledge-mcp),
which calls this service over HTTP exactly like `knowledge-backend` does.

## Endpoints

- `POST /tools/search_knowledge` - the frozen contract; body `{"question": "..."}`, returns
  `{"chunks": [...]}` (each chunk: `id`, `text`, `score`, `source`, `document`, `metadata`).
- `GET /system/health` - liveness, no external calls. Added for `mcp/knowledge-mcp`'s
  `ensure_api_running` tool (this service had no health endpoint before).
- `GET /system/configuration` - whether the OpenSearch credential is set, without exposing it.

## AWS Lambda readiness (Fase D, Tarea 9 del plan de desacoplamiento)

Best Lambda candidate of the four components: stateless, no SSE, no long-lived connections.
`RetrievalServiceLambdaHandler` wraps the existing `DispatcherServlet` via
`aws-serverless-java-container-springboot3` (`SpringDelegatingLambdaContainerHandler`) - compiles
and is included in the packaged jar, but **is not exercised by any test or local run**: it's only
ever invoked by the actual Lambda runtime, so it hasn't been proven end-to-end (no real Lambda
deployment in this plan, see `.claude/EPCC_PLAN_decoupling.md` §5). Register
`com.meetingknowledge.retrieval.RetrievalServiceLambdaHandler::handleRequest` as the function
handler when actually deploying.

**Known risk, not resolved here** (the plan's own §5 risk table): if OpenSearch sits inside a VPC,
putting this Lambda in that VPC too adds ENI-attach cold-start latency. Measure before committing
to it; Provisioned Concurrency is the usual mitigation if it's unacceptable.

## Secrets

`OPENSEARCH_PASSWORD` (and username/url/index), read via `@Value(...)` in
`OpenSearchKnnRepository` - not yet wired through the `SecretSource` extension point added in
`common-knowledge` (Fase D, Tarea 12); see that module's Javadoc for what a Lambda-friendly
implementation (AWS Secrets Manager/SSM) would need.
