# Prophet

A provenance-first knowledge base for the **Slayer** applied-research lab (Polish
LLMs). Prophet ingests heterogeneous sources into a graph of human-readable,
LLM-queryable notes and serves both audiences: humans via a roamable static site,
LLMs via MCP. ("Slayer" is the lab; Prophet is this project.)

**It is:** an ingest pipeline → a linked md+YAML note store (the source of truth)
→ a hybrid retrieval index (SQLite FTS5 + sqlite-vec + graph, fused with
Reciprocal Rank Fusion) → an MCP interface + a Hugo web renderer.

**It is not:** an agent framework, a chatbot, or a decay-based personal memory.
Knowledge is append-only and auditable — nothing is silently forgotten, and every
node and claim carries an exact provenance ref.

## Status

- **Hosted:** a public, read-only HTTP MCP at **`https://prophet.aszc.dev/mcp`**, no
  token. FTS + alias + graph, no vector lane. The corpus follows the public
  `slayerlabs/slayer` repository.
- **Local:** stdio MCP on macOS, with hybrid search when the **omlx** embedder runs
 .
- **Code-only repo.** The `kb/` corpus is built from its source and is not shipped
  here. `bb stats` reports its size, `bb eval:retrieval` its retrieval
  scorecard.
- **Known limits** are listed per component in [`docs/`](docs/overview.md); ideas in
  [`docs/roadmap.md`](docs/roadmap.md).

The live MCP surface is exactly five **read** tools — `search`, `get_node`,
`traverse`, `neighbors`, `whats_new`. There are no write tools. They are
served over **stdio** (`bb serve:mcp`) and **HTTP** (`bb serve:mcp-http`). The HTTP transport is **stateless
Streamable HTTP**: JSON-RPC over `POST /mcp`, `GET /mcp` → 405 (no server-initiated
stream), `GET /health` for liveness; it negotiates the client's
`MCP-Protocol-Version` and supports optional `Origin` allowlisting
(`MCP_ALLOWED_ORIGINS`) and static Bearer auth (`MCP_AUTH_TOKEN`) — both left **off**
on the hosted MVP, which is open over public data.

## Architecture at a glance

```
source repo ─► extract ─► resolve+link ─► store (md+YAML) ─► index (SQLite) ─┬─► MCP
                                                                            └─► web
```

Curated artifacts are parsed deterministically into linked nodes. Glossary concepts
and a cited State summary are derived from the store. Details:
[`docs/overview.md`](docs/overview.md).

## Quickstart

Runs on a clean clone with no embedder (FTS + alias + graph). The corpus is not
shipped, so build one from the bundled fixture. See
[`docs/quickstart.md`](docs/quickstart.md):

```sh
bb ingest:repo examples/sample-source sample-source  # build kb/ from a tiny demo source
bb index:rebuild                                     # derive kb.db from kb/
bb search "DemoEval"                                 # ranked nodes, each with a provenance ref
```

## Connect

**Hosted (open, no setup): one line, no token.** The public FTS-only endpoint is live:

```sh
claude mcp add --transport http slayer-kb https://prophet.aszc.dev/mcp
```

Any MCP client works the same way — per-client configs in [`CONNECT.md`](CONNECT.md).
Reads only, provenance-pinned, cross-lingual; no auth.

**Local (demo/preview): stdio + hybrid.** For the vector lane, build a corpus
(Quickstart above), start the local omlx embedder, then register the stdio server
(replace `/path/to/prophet` and the omlx key):

```sh
claude mcp add slayer-kb -s user \
  --env SLAYER_EMBED_URL=http://127.0.0.1:10240 \
  --env SLAYER_EMBED_API_KEY=<omlx-key> \
  --env SLAYER_EMBED_MODEL=Qwen3-Embedding-0.6B-8bit \
  -- /bin/sh -c 'cd /path/to/prophet && exec "$(command -v clojure)" -M:run serve-mcp'
```

## Self-host

**Hosted MVP — single FTS-only container (current).** `docker-compose.yml`
builds the `Dockerfile` image, rebuilds the corpus at boot from the public
`slayerlabs/slayer`, and serves MCP-HTTP + the static web on one port. No embedder
(vector lane inert), public and open. This is what runs at `prophet.aszc.dev`.

**Demo/preview — macOS + omlx.** No containers: install the JVM/Clojure
toolchain, run the local omlx embedder, then ingest → index → serve over stdio for the
**hybrid** (vector-enabled) experience. Full steps in
[`docs/quickstart.md`](docs/quickstart.md).

**Phase 2 — hosted embedder.** Turning the vector lane on (a CPU TEI sidecar or a hosted
API) is deferred to Slayer; omlx is Apple-Silicon-only and cannot run in the Linux
container.

## Repo map

| Path | What |
|---|---|
| `src/prophet/` | Clojure source (adapters, extract, resolve, store, index, mcp) |
| `kb/` | the note store (md+YAML) — source of truth; gitignored, built locally/on host |
| `kb.db` | derived SQLite/vector index (rebuildable from `kb/`) |
| `docs/` | one page per component |
| `eval/` | retrieval gold set |
| `examples/sample-source/` | tiny throwaway source for the quickstart |
| `web/` | generated Hugo site (rebuildable) |
| `bb.edn` / `deps.edn` | task runner + JVM deps |

## Docs

- [`docs/overview.md`](docs/overview.md): the system, with one page per component.
- License: [MIT](LICENSE) (covers the code; `kb/` content is a separate question).
- Security: [`SECURITY.md`](SECURITY.md).
