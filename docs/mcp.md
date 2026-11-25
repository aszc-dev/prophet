# MCP

Read-only MCP server over the index. Client setup: [CONNECT.md](../CONNECT.md).

## Tools

| Tool | Arguments | Returns |
|---|---|---|
| `search` | `query`, `limit` (10) | ranked hits, see [search.md](search.md) |
| `get_node` | `id` | the whole node, read from its file, with `source_url` on provenance and observations |
| `traverse` | `id`, `rel`, `depth` (2) | ids reachable over outgoing links, with hop distance |
| `neighbors` | `id` | direct links, `out` and `in` |
| `whats_new` | `moc`, `limit` (20) | nodes by `updated`, newest first |

Results are JSON in a text content block. A failing tool returns `isError: true` with
the message. There are no write tools.

Protocol versions: 2025-06-18, 2025-03-26, 2024-11-05. The client's version is echoed
when supported, otherwise the newest is returned. Server name: `prophet`.

## stdio

`bb serve:mcp`. JSON-RPC, one message per line. stdout carries only the protocol; logs
go to stderr.

## HTTP

`bb serve:mcp-http`, on `MCP_HTTP_HOST` (127.0.0.1) and `MCP_HTTP_PORT` or `PORT`
(8765). Stateless.

| Request | Response |
|---|---|
| `POST /mcp` | 200 with the JSON-RPC response; 202 for notifications |
| other methods on `/mcp` | 405 |
| body over 1 MiB | 413 |
| `GET /health` | 200 `{"status":"ok","db":...}` |
| `/` | static site from `PROPHET_WEB_DIR`, if set |

- `MCP_AUTH_TOKEN`: requires that bearer token (401). Unset means open.
- `MCP_ALLOWED_ORIGINS`: comma-separated; other origins get 403. Requests without an
  `Origin` header pass. Unset allows all.

## Telemetry

With `PROPHET_TELEMETRY_PATH` set, each tool call appends one JSON line: time, session,
transport, tool, arguments, result ids and count, top score, mode, latency, error. The
session is the process on stdio; on HTTP it is the `traceparent` trace id, else random
per request. A failed write never fails the call.

- `bb telemetry:stats`: usage summary.
- `bb telemetry:gaps`: searches with no results, a score under
  `PROPHET_TELEMETRY_SCORE_FLOOR`, or no following `get_node`. Candidates for the gold
  set after review.

Both rebuild `telemetry.db` from the log.

## Known limits

- `whats_new` reports every node as new after any upstream commit.
- `whats_new` with `moc` filters within the newest `3 × limit` nodes, so it can miss
  older ones. The facets named in its description are not the ones in the corpus.
- `visibility` is not enforced.
- No rate limiting in the server.
