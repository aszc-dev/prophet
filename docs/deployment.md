# Deployment

## Hosted

`https://prophet.aszc.dev` runs one container from `docker-compose.yml`: MCP over HTTP
at `/mcp`, the web at `/`, liveness at `/health`. Public, no token, no embedder.

Boot (`deploy/entrypoint.sh`):

1. Clone `PROPHET_SOURCE_REPO` to `/data/<PROPHET_SOURCE_CONFIG>`, or pull it.
2. Ingest, glossary, index, web. A failing glossary or web step is skipped; a failing
   ingest or index stops the boot.
3. Serve. Until then `/health` does not answer.

With no source repo set, the bundled `examples/sample-source` is served.

Every `PROPHET_REFRESH_SECONDS` (900 in compose) the source is fast-forwarded and the
steps repeat. The index is built as `kb.db.next` and renamed over `kb.db`; queries open
the database per call and pick it up. On failure the previous index stays.

Only telemetry is on a persistent volume. The source clone and `kb/` are rebuilt on
redeploy.

## Local

stdio MCP on macOS, with omlx for hybrid search. See [quickstart.md](quickstart.md).

## CI

On pull requests and pushes to `main`: format, lint, source boundary, tests, sqlite-vec
smoke, then ingest, index and search on the bundled fixture. Retrieval checks need the
real corpus and are run by hand.

## What is published

The repository holds code only. `kb/` is built from its source and never committed.
Code is MIT; licensing of corpus content is not covered.

## Known limits

- One source repository per deployment.
- The pipeline does not run synthesis, so State is pending.
- Superseded and archived history does not survive a redeploy.
- A refresh failure is visible only in the container log.
