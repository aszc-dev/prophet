# Search

The derived SQLite index and the ranking on top of it.

## Index

`bb index:rebuild` deletes the database and rebuilds it from the store. Path: `kb.db`,
or `PROPHET_DB_PATH`. sqlite-vec is vendored for macOS arm64, Linux x86_64 and Linux
aarch64 under `resources/native/`; `bb smoke` checks that it loads.

| Table | Content |
|---|---|
| `nodes` | id, type, title, status, visibility, moc, path, embedding_hash, updated |
| `links` | src_id, rel, dst_id |
| `provenance` | node_id, source, ref |
| `aliases` | alias, node_id |
| `nodes_fts` | FTS5 over title and body |
| `nodes_vocab` | FTS5 vocabulary of `nodes_fts`: in how many nodes each word occurs |
| `vec_nodes` | one 1024-dimensional vector per node, when an embedder is configured |

The indexed body is the node's observations.

## Ranking

Four lanes each return a ranked list, pooled at `max(40, 4 × limit)`:

| Lane | Weight |
|---|---|
| exact alias, case-insensitive | 3.0 |
| full text, title only | 1.5 |
| full text, title and body (BM25) | 1.0 |
| vector nearest neighbours | 1.5 |

They are fused by Reciprocal Rank Fusion: a node scores the sum of
`weight / (10 + rank)`. Ties break by id. Query words are joined with OR. A word that
occurs in more than 25% of nodes (`w`, `i`, `na`) is left out, unless every query word
is that common: fusion counts rank, not score, so such a word would otherwise credit
every node it touches.

A node with `defined-by` links (a glossary concept) is then moved to just after the
last of its definers that is in the list, so it never ranks above the nodes it copies
its text from. Its score is unchanged.

Each hit has id, title, type, status, score, provenance, `source_url` and a snippet.
A full-text match is shown with `[ ]` around matched words, unless the match sits
inside a URL or identifier. Other hits show the first 180 characters of the body.

## Embeddings

Configured by `SLAYER_EMBED_URL`, `SLAYER_EMBED_MODEL` (default
`Qwen3-Embedding-0.6B-8bit`) and `SLAYER_EMBED_API_KEY`, against an OpenAI-compatible
`/v1/embeddings`. Without a URL, or when the endpoint fails, the vector lane adds
nothing and search still works.

- Documents and queries must use the same model and runtime. The same text embedded by
  different runtimes can be nearly unrelated.
- Vectors are 1024 wide. `dimensions` is not sent at native width, because some servers
  reject it.
- Use `127.0.0.1`, not `localhost`: the JVM resolves the latter to IPv6, and omlx
  listens on IPv4.

## Reranker

Off unless `SLAYER_RERANK_URL` is set (`SLAYER_RERANK_MODEL`, `SLAYER_RERANK_API_KEY`,
`SLAYER_RERANK_POOL`, default 50). When on, a cross-encoder reorders the top of the
fused list. Any failure logs once and keeps the fused order.

It is off because of latency. `Qwen3-Reranker-0.6B-4bit` on local omlx raised MRR on
the 23-query gold set from 0.560 to 0.754 without vectors and from 0.654 to 0.723 with
them, at 5.7 to 7.4 s extra p95 per query (June 2026). `bb eval:rerank-ab` repeats the
comparison.

## Quality checks

- `bb eval:retrieval` scores `eval/retrieval-gold.edn`: recall@1/5/10 and MRR, overall
  and per language. Expected nodes are named by `source_key`. Some entries carry an
  `:answer`, the records a correct reply rests on; it is not scored.
- `bb eval:gate` fails when a score drops below the floor for the current mode. Entries
  marked `:expect-fail` are reported but not counted. Needs the real corpus.
- `bb eval:fidelity` reports observations that carry no content.

## Known limits

- An empty query returns an FTS error.
- Nodes marked `internal` are indexed and returned like any other.
- State is not part of the indexed body, although the code intends it to be.
