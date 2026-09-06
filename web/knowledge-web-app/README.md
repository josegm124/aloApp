# knowledge-web-app

React + TypeScript + Vite frontend. Speaks only to `knowledge-backend`
(`VITE_API_BASE_URL`, default `http://localhost:8080`) over the frozen contract in
`docs/contracts.md` - never touches `knowledge-retrieval-service`, `embedding-service`, or
OpenSearch directly. `src/api/ApiClient.ts` calls `POST /api/questions` and
`POST /api/questions/stream`; `src/speech/` handles mic input (Web Speech API); `src/history/`
keeps a local (browser-only) Q&A history stack.

Moved from `web-app/` to `web/knowledge-web-app/` for the same reason as the Java services (see
`.claude/EPCC_PLAN_decoupling.md` §3): mirrors `aloApp`'s layout (`web/` alongside `common/`,
`services/`, `mcp/`) so a future merge into that monorepo is a folder move, not a redesign. No
internal changes - same `package.json` name (`web-app`), same source, same `VITE_API_BASE_URL`
contract. Verified after the move: `npm run build` and `npm test` (22/22) both pass unchanged.

## Local run

```bash
npm install
npm run dev      # http://localhost:5173
```

## AWS Lambda

Not applicable - this is a static SPA (`npm run build` -> `dist/`), not a server process. It
would deploy to S3 + CloudFront (or any static host), unrelated to the Lambda work in Fase D of
the decoupling plan, which only concerns the three Java/Python services.
