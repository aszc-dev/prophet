# Overview

Prophet turns a research lab's scattered artifacts into linked notes with exact
sources, so a person or an LLM can ask what the current state of something is and
see where each fact came from.

```
source repo ─► ingest ─► linking ─► store (md+YAML)
                                       │
                          glossary ◄───┤
                          synthesis ◄──┤
                                       ▼
                               search index ─┬─► MCP
                                             └─► (web reads the store directly)
```

| Component | Spec | Code |
|---|---|---|
| Ingest | [ingest.md](ingest.md) | `ingest.clj`, `adapters/`, `extract/` |
| Linking | [linking.md](linking.md) | `resolve/link.clj` |
| Store | [store.md](store.md) | `store/node.clj`, `provenance.clj` |
| Glossary | [glossary.md](glossary.md) | `glossary.clj` |
| Synthesis | [synthesis.md](synthesis.md) | `synthesis.clj` |
| Search | [search.md](search.md) | `index/`, `eval/` |
| MCP | [mcp.md](mcp.md) | `mcp/` |
| Web | [web.md](web.md) | `web/build.clj`, `web/layouts/` |
| Deployment | [deployment.md](deployment.md) | `Dockerfile`, `docker-compose.yml`, `deploy/` |

Each spec describes current behaviour, including its known limits. Ideas live in
[roadmap.md](roadmap.md).

## Properties of the whole system

- **Files are the truth.** The notes are canonical; the index and the web are
  derived and rebuildable from them.
- **Everything has a source.** A fact without an exact source ref is not written.
- **Append-only.** Facts accumulate; replaced ones are marked, not erased.
- **Deterministic first.** Parsers do the work. An LLM is used only by the optional
  glossary definitions, and its output is validated or dropped.
- **Stable ids.** A node keeps its id across rebuilds and machines.

## Runtime

Clojure on the JVM, with Babashka as the task runner. sqlite-vec cannot be loaded
under Babashka, so tasks shell out to `clojure -M:run <command>`.
