# CLAUDE.md

Prophet is a provenance-first knowledge base for the **Slayer** applied-research lab
(Polish LLMs). It ingests lab repositories into linked md+YAML notes and serves them
to LLMs over MCP and to people as a static site. ("Slayer" is the lab; Prophet is this
project.)

Start with [docs/overview.md](docs/overview.md). Each component has one document in
`docs/` that specifies its exact behaviour; read it before changing the component and
update it in the same change.

## What must stay true

- Notes in `kb/` are canonical; `kb.db` and the web are derived and rebuildable.
- Every node and claim carries an exact source ref.
- Knowledge is appended or marked superseded/archived, not overwritten or erased.
- Node ids derive from `source_key` and do not change.
- Re-ingesting an unchanged commit is a no-op.
- Source-specific knowledge lives in `resources/sources/<name>.edn`, not in `src/`.
- LLM output never reaches the store unvalidated.

## Commands

`bb tasks` lists everything.

- `bb test`, `bb lint`, `bb fmt:check`, `bb fitness:sources`
- `bb ingest:repo <repo> <config>`, `bb dev:reingest`
- `bb stats`, `bb search <terms>`, `bb eval:gate`
- `bb serve:mcp`, `bb serve:mcp-http`

Docs, code and comments are in English.
