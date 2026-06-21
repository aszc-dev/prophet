# Decisions (ADR)

Settled decisions, with rationale and consequences, so they are not re-litigated.
Format per record: Context / Decision / Consequences / Risks.

---

## ADR-001 — md + YAML for storage; org-roam as a personal client

**Context.** The shared KB serves a ~162-person, web-first community and LLM
clients. One power user (the maintainer) lives in Emacs/org-roam.

**Decision.** Storage and interchange format is **md + YAML frontmatter**.
org-roam is a *personal authoring/reading client*, not the storage format,
bridged via the existing org→md toolchain (ox-hugo / pandoc), sharing the same
stable `id`.

**Consequences.** The whole md ecosystem (RAG chunkers, MCP knowledge tools, Hugo,
LLM priors) works out of the box. The maintainer keeps org ergonomics
(capture, refile, property inheritance, babel) locally and flattens on export.

**Risks.** Round-trip fidelity org↔md at the property level; keep frontmatter
flat enough to survive both directions.

---

## ADR-002 — Append-only + supersede; no biological decay

**Context.** Compared against `greg00ry/the-brain`, whose headline feature is
strength-based decay/pruning of memories.

**Decision.** Memory is **append-only**; replaced facts are marked
`superseded` with a pointer; removed sources become `archived`. Nothing is
pruned or silently forgotten.

**Consequences.** Full audit trail and lineage — which is the lab's product, not
noise. Aligns with "lineage i disclosure". Storage grows monotonically (cheap for
text).

**Risks.** Synthesis must actively down-weight stale info (recency) so the
"current state" stays readable despite never deleting history.

---

## ADR-003 — Provenance is mandatory

**Context.** The lab's culture: "held-out albo nic", published a contaminated mix
with full disclosure rather than hiding it. A KB without citations will not be
trusted here.

**Decision.** Every node and every synthesized claim carries >=1 exact
provenance ref. No provenance → not written. Synthesis emits no uncited claim
(hard guardrail, checked in CI).

**Consequences.** Trust; reproducibility; the engine encodes the community's norm
instead of fighting it.

**Risks.** Extraction must always carry the ref through; a claim that loses its
ref is dropped, which can lose signal — acceptable trade.

---

## ADR-004 — Hybrid retrieval (FTS + vector + graph), not pure vector

**Context.** Corpus spans chat ↔ repo ↔ docs; many queries are relational /
multi-hop. Pure vector RAG is competitive only on flat semantic lookups; graph
traversal wins materially on multi-hop, at higher operational cost.

**Decision.** Combine FTS5 (BM25) + sqlite-vec (cosine) + typed-graph traversal
behind one `search`.

**Consequences.** Multi-hop questions (decision → experiment → dataset → license)
are answerable with traceable paths.

**Risks.** More moving parts than a single vector index. Mitigated by keeping all
three in one SQLite file.

---

## ADR-005 — Deterministic-first ingest; local small LLM only for gaps

**Context.** Limited time/compute; no appetite for large experiments. Tier A is
already structured.

**Decision.** Parse what the source structures; invoke a small **local MLX** model
only to fill genuine gaps (freeform extraction, summarization). Tier A should call
the LLM almost never.

**Consequences.** v0–v0.5 need no GPU/training; cheap, fast, offline.

**Risks.** LLM JSON reliability on Tier B → strict schema validation, one retry,
then review queue.

---

## ADR-006 — SQLite + FTS5 + sqlite-vec as the index

**Context.** Want a single-file, local, rebuildable index with lexical + semantic
+ graph in one place; Clojure/Babashka stack.

**Decision.** SQLite with FTS5 and the `sqlite-vec` extension. Index is derived,
never authoritative.

**Consequences.** Zero infra; trivial backup; rebuildable from md.

**Risks.** **Loading the `sqlite-vec` extension from Clojure/Babashka.** Validate
early: JVM via `next.jdbc` + sqlite-jdbc with `enable_load_extension`; if Babashka
can't load it cleanly, run the vector path in a small JVM Clojure service and keep
BB for the rest. Decide this in a spike before committing v0's index design.

**Spike result (2026-06-18) — RESOLVED, Plan B confirmed.** Tested on macOS
arm64 (sqlite-vec `vec0.dylib` v0.1.9):

- ✅ **JVM Clojure path works fully.** `clojure` CLI + `org.xerial/sqlite-jdbc
  3.49.1.0`, opening the connection with
  `SQLiteConfig.enableLoadExtension(true)` then `select load_extension('vec0')`.
  Verified: `vec_version() = v0.1.9`; `vec0` virtual table create + `match`/KNN
  ordering; FTS5 (bundled in sqlite-jdbc) and `vec0` coexist in one **file-backed**
  DB and survive close/reopen. This is the rebuildable single-file index from the
  decision above.
- ❌ **Babashka cannot load sqlite-vec — both BB sub-paths fail:**
  - sqlite-jdbc as a BB JVM dep → `Unable to resolve classname:
    org.sqlite.SQLiteConfig` (classes absent from BB's GraalVM native image; the
    JNI-backed driver isn't loadable this way).
  - `org.babashka/go-sqlite3` pod (0.2.4) → `load_extension(...)` returns **`not
    authorized`** (mattn/go-sqlite3 ships with extension loading disabled).

**Consequent stack decision.** The **`index/*` layer runs on the JVM** (Clojure +
sqlite-jdbc). Babashka stays the task runner / CLI glue and hosts the source
adapters and pure transforms (`extract/*`, `resolve/*` are pure fns over data,
runnable from either runtime). BB tasks that touch the index shell out to a
`clojure -M` entrypoint. The MCP server is JVM Clojure regardless. `vec0.dylib`
is **arch-specific** — vendor per-arch (arm64 confirmed; x86_64 untested) and
resolve the path at runtime.

---

## ADR-007 — Clojure + Babashka stack

**Context.** Maintainer's primary expertise; scriptable; pure-fn friendly for
transforms.

**Decision.** Pipeline and tooling in Clojure + Babashka. Pure functions for
transforms; IO (git, http, sqlite, fs) isolated at the edges. MCP server in
Clojure.

**Consequences.** Fast iteration for the maintainer; good fit for the
data-transform shape of the pipeline.

**Risks.** Some ecosystem pieces (sqlite-vec, MCP server libs) are less mature in
Clojure — spike each before depending on it.

---

## ADR-008 — Governance: open reads, gated writes, reviewed new nodes

**Context.** Shared graph for a large community; auto-writing invites junk.

**Decision.** MCP reads are open. Writes are provenance-gated. New nodes/links go
to a **review queue**, not the live graph. Observations with valid provenance may
auto-append.

**Consequences.** The canonical graph stays clean; contributions are still cheap.

**Risks.** Review becomes a bottleneck → keep the queue lightweight (PR-style),
and let well-formed provenance-bearing observations through automatically.

---

## ADR-009 — Embedding dimension pinned at 1024; model swap via MRL truncation

**Context.** The `vec_nodes` table fixes a vector dimension at DDL time
(`vec0(... embedding FLOAT[N])`). Changing `N` later means dropping and
rebuilding the vector table against a re-embedded corpus — a real migration we
want to avoid as the model evolves (0.6B → 4B/8B as the corpus and quality bar
grow).

**Decision.** Pin **`N = 1024`**. v0 default embedder is
**`mlx-community/Qwen3-Embedding-0.6B-8bit`** (1024 native dims; 8-bit MLX quant —
negligible quality loss at this size, lower memory), served over an
OpenAI-compatible `/v1/embeddings` endpoint. The whole Qwen3-Embedding family
supports **Matryoshka (MRL)**, so a later swap to 4B (2560) / 8B (4096) keeps the
schema: request `dimensions: 1024` (or truncate client-side) for a minimal quality
drop and no migration. Stub vs real embeddings is therefore a **data** decision,
never a schema one.

**Serving (operational) — SUPERSEDED (see ADR-010, then ADR-013).** The original
serving guidance (omlx for dev) is kept here as history. The runtime later moved to
**TEI** (ADR-010), then back to **local omlx** for the demo phase with TEI/hosted
parked (ADR-013, current). The dimension-pin decision above still stands. The endpoint was
**omlx** (`omlx serve`, model symlinked under `~/.omlx/models/<org>/<name>/`),
**not** `mlx_lm.server` — the latter exposes only completions, not
`/v1/embeddings`. Two gotchas, both load-bearing:

- `SLAYER_EMBED_URL` must use **`127.0.0.1`**, never `localhost`. The JVM
  HttpClient resolves `localhost` to IPv6 `::1`, but the MLX servers bind IPv4 only
  → `ConnectException`.
- omlx requires a bearer token — set `SLAYER_EMBED_API_KEY`.

The optional grounded-definition gap-fill (glossary) uses the **same conventions**
on its own chat endpoint: `SLAYER_CHAT_URL` (same `127.0.0.1` rule), `SLAYER_CHAT_MODEL`
(default `mlx-community/Qwen3-8B-4bit`), `SLAYER_CHAT_API_KEY`.

**Inert-stub rule.** When the embedding endpoint is absent, v0 may write
placeholder vectors **only** to exercise the write path. Stub vectors are
**inert**: the hybrid blend weights `vec` at 0 and they never enter ranking. A
deterministic hash vector has no cosine meaning; blending it poisons results.
Embeddings are off the v0 critical path (FTS + exact + graph carry the acceptance
queries); real `vec` becomes load-bearing at Tier B (Discord fuzzy resolver).

**Consequences.** Schema survives every planned model change; v0 ships whether or
not the endpoint is up; the index DDL can hardcode `FLOAT[1024]` now.

**Risks.** Server-side MRL can be finicky — e.g. vLLM returns the full dimension
by default and 400s on a `dimensions` request unless launched with
`--hf-overrides '{"is_matryoshka": true, ...}'`. Verify the chosen MLX server
honors `dimensions: 1024` before pinning a larger model; until then keep 0.6B,
whose native width already is 1024.

## ADR-010 — TEI is the embedding runtime (supersedes ADR-009's serving section)

**Status: SUPERSEDED for the demo phase by ADR-013.** TEI and the containerized path
are *parked* (the future hosted phase); the current demo/preview runtime is local
omlx. The decision below is retained as history.

**Context.** Qwen3-Embedding vectors are **not interchangeable across runtimes**:
the same text embedded by different runtimes (omlx/MLX vs TEI vs vLLM) can land at
cosine < 0.2. Document vectors and query vectors must come from one runtime + one
model revision, or retrieval silently breaks. ADR-009 picked omlx for local dev;
that does not generalize to CI and the deploy host.

**Decision.** **HuggingFace Text Embeddings Inference (TEI)** is the one embedding
runtime everywhere — dev, CI, and prod. Pin the image
(`ghcr.io/huggingface/text-embeddings-inference:cpu-1.8`) and the model
(`Qwen/Qwen3-Embedding-0.6B`); these pins are the dev=CI=prod contract. The
dimension stays 1024 (ADR-009). A developer may use any endpoint locally, but
vectors that enter `kb.db` must come from the pinned TEI.

**Operational.**
- TEI exposes the OpenAI-compatible `/v1/embeddings`; the client posts there
  (`SLAYER_EMBED_URL` + `SLAYER_EMBED_MODEL`).
- **Do not send `:dimensions` at native width** — TEI (and vLLM) 400 on it. The
  client omits the param at 1024 and sends it only for genuine MRL truncation
  (`embed/request-body`).
- TEI L2-normalizes server-side; `vec_nodes` uses sqlite-vec's default L2 metric,
  so L2-rank == cosine-rank on unit vectors. No client-side normalization.
- The `127.0.0.1`-not-`localhost` IPv6 gotcha (ADR-009) applies to host-local
  endpoints; across the container network the service name resolves to IPv4.
- This model has no ONNX export, so TEI uses its Candle CPU backend. cpu-1.7's
  Candle backend aborts at warmup on some CPUs ("Intel MKL ERROR: Parameter N …
  GEMM"); cpu-1.8 fixes it. Pass `--auto-truncate` (required when
  `--max-batch-tokens` is below the model's max input length).

**Validation (Gate B).** The omlx baseline does not carry over by assumption.
Before ratcheting `eval:gate`, re-run `eval/retrieval-gold.edn` with TEI producing
**both** document and query vectors on the host and confirm the numbers reproduce
(target r@10 ≈ 95%, EN r@10 ≈ 90%, PL 100%). Commit the TEI scorecard as the new
floor only after it passes.

## ADR-011 — MCP telemetry: append-only tool-call log feeding the gold-set eval

**Context.** We want to know which real queries retrieval serves well or poorly,
to grow `eval/retrieval-gold.edn` from real traffic instead of hand-authoring. The
server makes no LLM calls — this is retrieval/tool-span capture, not LLM
observability. At current scale a platform/collector (Langfuse, Phoenix, OTLP) is
unjustified overhead.

**Decision.** Capture every tool call at the single shared chokepoint
(`server/handle`, `tools/call`) as one append-only JSONL record. The JSONL is the
primary record (captured events — not regenerable from `kb/`); `telemetry.db` is a
**derived** mirror of it (rebuilt by `bb telemetry:gaps`, reusing the `index.*`
SQLite layer). Neither is `kb.db`, and `bb index:rebuild` never touches them.

**Properties.**
- **Inert by default.** No sink unless `PROPHET_TELEMETRY_PATH` is set; `emit!` is
  then a no-op (mirrors the embed-disabled pattern, ADR-009) and never throws.
  Writes are serialized for the multi-threaded HTTP transport.
- **`handle` stays pure-ish.** Signature unchanged; `session_id`/`transport` flow
  via dynamic vars bound per transport (stdio = one session; http = the W3C
  `traceparent` trace-id when present, else a fresh uuid).
- **OTel-mappable, not OTel-literal.** Records use SQL-friendly keys; the shape is
  a lossless superset of the OTel tool-span + retrieval-span attributes
  (`tool`→`gen_ai.tool.name`, `args`→`gen_ai.tool.call.arguments`,
  `result_ids`/`result_count`→retrieval-span document ids/count,
  `latency_ms`→span duration, `is_error`/`error_msg`→span status,
  `session_id`→trace correlation). An OTLP exporter is a pure rename, deferred.

**Gap distillation.** `bb telemetry:gaps` mirrors the JSONL into `telemetry.db` and
emits EDN candidate gold-set queries: searches that returned nothing, scored below a
floor (`PROPHET_TELEMETRY_SCORE_FLOOR`), or had no follow-up `get_node` on any
returned id within the same session — shaped for hand-labelling into the gold set.

**Open question (future work).** A successful retrieval and a poor one both return
HTTP 200, so the query log alone cannot judge retrieval quality. The implicit
follow-up `get_node` signal is a weak proxy; an explicit `feedback` tool would be
stronger but breaks the v0 read-only contract (ADR-008). Revisit with the v1.5
write/synth tools (which will make real LLM calls and justify a fuller exporter).

## ADR-013 — Demo phase: self-hosted macOS + local omlx embeddings (defer hosted inference)

**Context.** The hosted-embeddings path explored after ADR-010 did not pan out for a
shippable deployment:
- **TEI on CPU** (ADR-010) is too slow on the shared deploy VPS — embedding the
  corpus on first boot blocks startup past any acceptable window, and the Candle CPU
  backend OOMs under tight memory caps. CPU inference is out.
- A **serverless Gemini** runtime (drafted as ADR-012, **withdrawn before commit**)
  was rejected for the demo: it makes a preview depend on a third-party API we do not
  own, on a free tier whose data-use and rate limits we do not control.

We need a working demo/preview now, on owned hardware. The **local omlx** server
(MLX on Apple Silicon GPU) was the original dev embedder and **already works**: it
serves an OpenAI-compatible `/v1/embeddings`, and its `Qwen3-Embedding-0.6B-8bit`
@ 1024-d vectors are the baseline the gold set was measured against.

**Decision.** For the **demo/preview phase**, the embedding runtime is the **local
omlx** server:
- `SLAYER_EMBED_URL=http://127.0.0.1:10240`, `SLAYER_EMBED_MODEL=Qwen3-Embedding-0.6B-8bit`,
  `SLAYER_EMBED_API_KEY=<omlx bearer>`. Dimension stays **1024** (ADR-009 pin holds);
  `vec_nodes` is `FLOAT[1024]`. The client omits `:dimensions` at native width.
- The MCP server is served **over stdio** on macOS (`bb serve:mcp`, registered via
  `claude mcp add`) — no public transport for the preview.
- ADR-010's single-runtime invariant still holds: document and query vectors both
  come from omlx; vectors are not interchangeable across runtimes.

**Status of prior decisions.** ADR-010 (TEI) and the containerized deployment
(Docker, MCP-HTTP + static site) are **parked**, not removed — they are the
future *hosted* path. omlx is Apple-Silicon-only and cannot run in the Linux
container, so the container path is inherently the hosted-inference path. ADR-012
(Gemini) is **withdrawn (not adopted)**.

**Hosted inference is deferred to Slayer.** Stable online inference (a hosted GPU
embedder, or a paid embeddings API) is a resourced effort the solo maintainer is not
taking on now; the lab has the resources for it. When that lands, revisit the runtime
choice and re-run Gate B against it.

**Consequences.**
- Deployment for the demo is bare macOS + stdio — no Docker, no external API
  dependency, reproducible on the maintainer's machine.
- 1024 is the **original measured baseline**, so `eval:gate` keeps its current floor:
  Gate B is a **re-confirmation** (re-run `eval/retrieval-gold.edn` with omlx on the
  real corpus and verify the numbers hold), not a re-baseline.
- The vector index is **derived** (invariant #1), so switching back — or forward to a
  hosted runtime later — is just a full re-embed + `bb index:rebuild`, no
  canonical-store migration.

**Risks.** The demo depends on the maintainer's Mac + omlx being up; not suitable for
always-on public exposure (that waits on the deferred hosted path).

## ADR-014 — Going-public decisions: code-only repo, identity `prophet`, MIT license

The three decisions that gated the public release are settled and recorded here; the
working notes that tracked them are no longer kept in the tree.

**1. Code-only, no `kb/` corpus — DECIDED.** The repository ships code only. The
`kb/` note store holds the lab's private data lineage, so it is untracked,
gitignored, and was purged from git history; it is never redistributed here. The
corpus is rebuilt locally or on the deploy host from its public source repo
`slayerlabs/slayer` (`bb ingest:repo`), and only `visibility: public` nodes reach the
public web/MCP. Licensing of `kb/` content is a separate question, out of scope for
this code repo.

**2. One public identity — `prophet` — DECIDED.** The repo, the namespace tree
(`src/prophet/`), `deps.edn` `:main-opts`, and the MCP `serverInfo.name` are all
`prophet`. Provenance refs to the upstream `slayerlabs/slayer` are unchanged.

**3. License — MIT — DECIDED.** `LICENSE` (SPDX `MIT`) at the repo root covers the
code; it is referenced from the README. `kb/` content licensing is deferred with
decision 1.

## ADR-015 — Hosted MVP: public, open, FTS-only HTTP MCP on a self-hosted host

**Context.** ADR-013 deferred *hosted inference* and parked the whole container path,
leaving the demo at macOS + stdio. But the value a consumer wants — a shared, always-on
HTTP MCP over the live corpus — does not depend on inference. Only the embedder was the
blocker, and the vector lane is not on the critical path: FTS + exact-alias + graph
already carry retrieval (gold set r@10 ≈ 0.95), and with no `SLAYER_EMBED_URL` the RRF
fusion simply drops the inert vector lane (`index/query.clj`). The corpus is rebuilt at
boot from the **public** `slayerlabs/slayer` (entrypoint clone → ingest → glossary →
index → web), so *where* it runs is fungible — a small always-on container is enough.
The maintainer already operates a self-hosted always-on host, and `prophet.aszc.dev`
already resolves to it over HTTPS.

**Decision.** Ship a **hosted MVP now**, in the FTS-only variant:
- **Single FTS-only container**, reproducible from the repo via a committed
  `docker-compose.yml` (one service `prophet`, built from the `Dockerfile`,
  boot-rebuild from `PROPHET_SOURCE_REPO` = public `slayerlabs/slayer`). No embedder:
  `SLAYER_EMBED_URL` is unset, so the vector lane is inert by design.
- **Public and open.** The data is public and the surface is read-only (ADR-008), so the
  MVP runs with **no bearer** (`MCP_AUTH_TOKEN` unset) and **no Origin allowlist**
  (`MCP_ALLOWED_ORIGINS` unset) — minimum friction for agent consumers. Both controls
  remain available in the HTTP transport and can be flipped on if abuse appears.
- **Endpoint.** `https://prophet.aszc.dev/mcp` (MCP), `/health` (liveness), `/` (the
  static Hugo site), all from the one JVM process (`bb serve:mcp-http`).
- **Freshness.** A scheduled redeploy (~15 min) re-runs the boot pipeline against the
  latest public source, so `whats_new` reflects upstream changes. Push-to-`main`
  autodeploy (GitHub App source) ships code changes.

**Status of prior decisions.** This **un-parks** the container / MCP-HTTP + static-site
path from ADR-013, **in the FTS-only variant only**. Hosted *inference* stays deferred
to Slayer (ADR-013): turning the vector lane on — a CPU TEI sidecar (ADR-010) or a paid
embeddings API — is **Phase 2**, governed by the single-runtime vector invariant
(ADR-010) and re-validated against Gate B. The `docker-compose.yml` removed when the
path was parked is re-added here as the reproducible deploy unit.

**Consequences.**
- A live, shared HTTP MCP + public web at ~zero new infra, consumable by any MCP client
  today (`claude mcp add --transport http`).
- The index is **derived** (invariant #1), so enabling the embedder later is a re-embed
  + `bb index:rebuild` — no canonical-store migration, no schema change (`FLOAT[1024]`
  already pinned, ADR-009).

**Risks.**
- **Open endpoint = unauthenticated compute.** Reads are cheap SQLite/FTS lookups; if
  load or abuse warrants it, flip on the bearer/allowlist or add edge rate-limiting.
- **No vector recall** in the MVP — cross-lingual expansion is weaker than the hybrid
  baseline. Accepted: the gold set passes on FTS + alias + graph.
- Availability tracks the self-hosted host; not yet a hardened public SLA.

## ADR-016 — State synthesis: decoupled idempotent enrichment behind a strategy seam

**Context.** A node's prose body has two sections: `## Observations` (append-only,
every line ref-bearing) and `## State` (the synthesized answer). Today State is
populated only when an extractor carries a source field (`:opis`/`:summary`/
`:hypothesis`); the rest render `_pending synthesis_`. An external agent
dogfooding the MCP surface gets observations + provenance but **no answer**, and
must round-trip to `source_url` to read it. We want State filled without an LLM,
embedder, or any query-time work.

**Decision.** State synthesis is a **decoupled, idempotent enrichment** over
already-ingested nodes, behind a single chokepoint
(`prophet.synthesis/synthesize-node`) that dispatches on `:strategy`.

- **v1.4 = `:extractive`** (shipped): State is a *pure function* of node content —
  it **selects** the top 1–2 existing observations and writes their text
  **verbatim**, each line keeping its existing `[ref]`. No new tokens, no
  paraphrase, no merge. Selection-only, so provenance is inherited unchanged.
- **v1.5 = `:abstractive`** (declared, not built): a small local LLM, **Tier A
  only**, model-pinned, with the prompt-hash recorded as State provenance. The
  seam exists so this slots in without touching the serve path.

**Selection order (auditable tiebreak).**
`ref-count desc → source priority (resources/sources/*.edn) → stable insertion
order`. On the current corpus every observation carries exactly one ref and there
is a single source, so this reduces to **stable insertion order** (the first 1–2
observations as ingested). The full key is documented here so it stays auditable
when multi-ref observations and additional sources arrive.

**Serve path stays stateless/deterministic — synthesis never runs at query time.**
It is a separate pass (`bb synthesis:run`), wired into `dev:reingest` after
`glossary:build` and before `index:rebuild` so synthesized State lands in the
derived index/web.

**Persistence (the non-obvious part).** State is a *body section*, not a hashed
frontmatter field: `store/upsert!`'s content-hash covers `[:type :title :status
:provenance :links :moc :tags :aliases :definition :observations]` — **not
`:state`** — and `md->node` parses observations back but not the `## State`
prose. So synthesis **must not** route through `upsert!` (the hash wouldn't
change → no write). It owns its own writer: render the node with the new
`:state` via `store/node->md`, compare to the current `## State` block (read back
with the same regex `glossary/state-text` uses), and **write only when it
differs**. Re-running on an unchanged node is a byte-identical no-op (invariant:
no node-count churn on re-ingest).

**Orphan handling (provenance-or-nothing, invariant #3).**
- **Runtime degrades gracefully:** if a selected observation's ref does not
  resolve (`provenance/ref->url` → nil), the node is left `pending`, counted in
  the report, and logged — synthesis never throws, so ingest never crashes.
- **CI gate hard-fails:** a separate verification scans every written `## State`
  for refs and exits non-zero on any unresolvable one. The two together mean an
  orphan claim can neither be silently written (runtime guard) nor silently
  shipped (CI gate).

**Consequences.**
- Agents get an answer in `get_node`/`search` without a round-trip, with the
  source ref already attached to each State line.
- State is fully rebuildable from the files (invariant #1): it is selection over
  observations that are themselves derived from pinned sources.
- The abstractive upgrade is a strategy addition, not a rewrite.

**Risks.**
- Extractive State can be terse (it is literally the top observations). Accepted:
  it is correct and cited; richer prose is the v1.5 abstractive job.
- A node with zero observations stays `pending` — legitimate, surfaced in the
  count, not an error.

## ADR-017 — Observation-completeness contract: kinded observations, salience, presence gate

**Context.** ADR-016 made State a selection over observations, but the layer that
feeds it was thin. Measured live on `prophet.aszc.dev/mcp` (commit `2760f7e`):

- **E1 — the extractor dropped the scientific payload.** `experiments.json#v3-trained`
  materialized 4 observations (`base/method/status/date`); the result (`66.8`), the
  decision (`note`), the config (`train_cfg`/`data`) and the cost (`log_note`) were
  all lost. The extractor read top-level scalars only, ignoring nested objects
  (`eval`, `train_cfg`, `curves`) and long-text fields.
- **E2 — concept nodes were empty shells.** `held-out` and others had
  `observations: []` and `_pending` State despite carrying `defined-by` links; the
  glossary answered nothing for "what is X".
- **E3 — State could be ungrounded.** A dataset's `opis`/summary leaked straight
  into `## State` with no inline ref, and the gate checked ref *resolvability*, not
  *presence*, so ref-less prose State passed.

**Decision.** A node's observations are the contract; State and the glossary are
projections of them. Four parts:

**1. Closed `:kind` on every observation.** Each observation carries exactly one of
`:result :decision :method :config :meta :link :definition`. Without a salience
signal an extractive State over 7–15 heterogeneous observations re-picks an
arbitrary line (this is why `v3-trained` State showed `method`, not the result).
`:kind` is stored on the observation line as `{kind}` after the ref
(`- <date>? [<ref>] {kind}? <text>`); it is optional, so kind-less prose
observations round-trip byte-identically. `:kind` is part of `:observations`, which
the content-hash covers, so its introduction is a one-time full corpus rewrite
(done by a cold rebuild — `kb/` is derived and regenerates stable ULIDs from
`source_key`); determinism holds afterward.

**2. Field → observation mapping is DATA.** The mapping lives in
`resources/sources/<src>.edn` under each JSON spec's `:observations`, mirroring the
path→kind table — the lab tunes which field becomes which kind/template without
touching the engine. `extract/json` interprets a small grammar: single/multi field,
nested path, map fan-out (`:each :kv`, source-order-preserving via clj-yaml),
rolled map (`:roll`, sorted `:val-desc`/`:key-asc`), derived last-point
(`:pick :last-y`), and matrix rows (`:each :row`, pairing `vals` with `cols`).
Long-text fields (`note`, `log_note`) are stored **verbatim, never sentence-split**.
Null / empty / `—` placeholders emit nothing. State is **never** set by an
extractor (this kills E3 at the root).

**3. State salience (extractive selection).** Synthesis orders a node's
observations by a per-node-type plan, then source order within a kind:
`experiment`/`axis` → `:result` (≤3) → `:decision` (1) → `:method` (1);
`dataset`/`benchmark`/`concept` → `:definition` (1) → `:meta` (≤2). A result-less
experiment is legitimate — an empty slice contributes nothing. Kind-less nodes
(prose sources) fall back to the top-2 in insertion order. Each State line is
capped for display (~200 chars); the observation stays full on disk.

**4. Presence gate.** The synthesis runner (`bb synthesis:run`, the CI gate) now
fails if any non-empty State line lacks a ref — presence, not only resolvability.
Ref-less prose that leaked into State is caught, not ignored.

**Glossary grounding.** A concept copies the `:definition` observations of its
`defined-by` nodes (their `opis`/lead), keeping each ref — deterministic, no LLM
(that stays the optional `define!` gap-fill). Prose `source` nodes emit their lead
paragraph as a `:definition` observation (carrying the node ref), which both
synthesizes their State and grounds concepts they define. A concept whose definers
carry no definition stays pending and is counted (`bb stats :concept-pending`).

**Typed links from content.** Experiment/dataset/axis nodes resolve in-content
entity mentions to typed links through the alias table (whole-token, diacritic-
folded): a benchmark/dataset/model named in title+observations →
`:uses-benchmark`/`:uses-dataset`/`:base-model`. No hand-wiring; `traverse` now
reaches the named entity.

**Invariant added.** *State originates only from observations.* No extractor field
may reach `## State` except by first becoming an observation. This is what makes
the presence gate sufficient: every State line is a selected observation and so
carries that observation's ref.

**Persistence/determinism notes.**
- `md->node` parses observations **only from the `## Observations` section**.
  Synthesized State lines share the `- [ref] text` shape; scanning the whole body
  re-ingested them as phantom observations and churned the store.
- `glossary/scan-text` excludes State (it is synthesized from the same observations
  and written *after* glossary in the pipeline; scanning it made concept derivation
  depend on synthesis order).

**Consequences.** `v3-trained` materializes 14 observations and State surfaces the
result; the glossary answers "what is held-out"; `traverse` works on experiments;
the gate enforces provenance presence. Re-ingest stays a byte-identical no-op.

**Risks.**
- Tagging a prose doc's lead as `:definition` is a heuristic; for non-definitional
  docs it is still a faithful, ref-bearing summary, and concepts only pull it from
  title-subject definers.
- The mapping grammar grows with new source shapes; it stays data (EDN), reviewed
  per source, not engine code.

## ADR-018 — Engine/source boundary: a new KB is config, not a fork

**Context.** The seam already exists: `SourceAdapter` (discover/fetch/changed) with
`RawItem` as the only boundary that crosses into `extract → resolve → store →
index → synth → mcp`, and source-specific knowledge already lives as **data** in
`resources/sources/<name>.edn` (`:github`, `:shortname`, `:kind-rules`,
`:json-specs`). What was missing is (a) an ADR naming this as the governing
invariant, and (b) closing the one remaining leak of source-specifics back into the
engine:
- `ingest/load-config` defaulted the config `name` to the clone-dir **basename** and
  silently fell back to Hugo defaults when no config matched, so a missing/wrong
  name ingested ~0 nodes (root cause of P0-2; encoded in `ingest_config_test.clj`).

Two earlier leaks are **already closed** and are pinned here as fitness functions,
not reopened: `web/build.clj` resolves provenance URLs only through
`provenance/ref->url` (no hardcoded org/repo map), and `test/sources/parityrepo.edn`
already asserts web + provenance resolve org/repo from config, not code.

**Decision.** The engine (`src/prophet/**`) is **source-agnostic**; everything
source-specific is **data** under `resources/sources/<name>.edn`. A new KB is:
1. one `<name>.edn` (`:github`, `:shortname`, `:kind-rules`, `:json-specs`),
2. optionally generic-`:json` specs for its structured files,
3. its own `eval/<name>-gold.edn`,
4. **nothing in `src/`** — unless a source has a genuinely new *shape* that no
   `:json-spec` can express, in which case a new extractor is the **exception**.

Sub-rules that keep the line from eroding:
- **Single extractor registry.** `extract-for` is a `defmulti` dispatched on
  `RawItem` `:kind`; every kind is a `defmethod` in `ingest.clj` and nothing
  dispatches elsewhere. The current set: `:log :page :card :config :doc :json
  :leaderboard` (plus a `:default` → nil for kinds with no extractor, e.g. `:code`
  `:data`). Prefer the generic `:json` extractor (driven by `:json-specs`) over a
  bespoke one; a bespoke extractor is allowed only when the shape is not expressible
  as a json-spec (graph-heavy or freeform sources), is registered at this single
  dispatch, and carries a one-line justification here. No extractor outside the
  dispatch; no source string baked into one.
- **Config name is explicit, never derived.** `load-config` with an unknown name
  **throws**; the silent basename fallback is removed and `ingest-repo!` requires an
  explicit `config-name`. A degraded ingest errors, it does not return a near-empty
  corpus that passes smoke. The tracked quickstart fixture gets its own
  `resources/sources/sample-source.edn` rather than relying on a derived default.
- **One source of truth for provenance URLs.** Org/repo→blob-URL is `:github` in the
  source config, resolved only via `provenance/ref->url`; web resolves through the
  same fn (already true — pinned by `parityrepo.edn`).

**Boundary (explicit).**
- *Engine (source-agnostic, in `src/`):* `SourceAdapter` protocol + `RawItem`
  contract; the `extract-for` dispatch and the extractor set; `resolve`/alias table;
  `store` (append-only + supersede, ADR-002); `index` (FTS5 + sqlite-vec + graph +
  RRF, ADR-004/006); the synthesis strategy seam (ADR-016); MCP transport; the
  `eval` runner; the telemetry chokepoint (ADR-011).
- *Config (per KB):* `resources/sources/<name>.edn` (`:github`, `:shortname`,
  `:kind-rules`, `:json-specs`); `eval/<name>-gold.edn`; embedder model + dims (the
  ADR-009 1024 pin is a default, not a per-source lock); visibility/consent defaults
  (Tier A/B, ADR-008/010).

**Fitness functions (CI-enforced).**
- `bb fitness:sources` — no source literal (`slayerlabs`, `"slayer"`, any org/repo,
  `slayer.fabryka`) appears in `src/**`; the only home for those is
  `resources/sources/*.edn`.
- `parityrepo.edn` test: web + provenance (+ any new consumer) resolve org/repo only
  from source config.
- `load-config` unit test: an unknown name throws; it does not return defaults.

**Consequences.** Generalization cost drops to ~0 incremental: a new corpus is
drop-in per source config, and Slayer itself gets cleaner — the basename leak
closes. The moat is untouched: it lives in curation + provenance discipline +
workflow embeddedness, never in the engine.

**Risks.** Premature generalization beyond config-hardening: this ADR is justified
by **Slayer hygiene alone**; a *second* KB stays gated on a real second corpus with
a real owner (N=1 today). Bespoke extractors are an escape hatch that, unchecked,
re-forks the engine — the single-dispatch registry + per-extractor justification is
the guard. The generic `:json` spec will not cover graph-heavy or narrative
sources; those legitimately need extractors, named here rather than smuggled in.

**Non-goals.** A standalone KB-framework product/repo; multi-tenancy; runtime config
hot-swap. None are warranted at current scale.

## ADR-019 — Cross-encoder reranker: evaluated, NOT adopted (quality wins, latency disqualifies)

**Status: evaluated, not adopted.** The seam ships **inert by default**; no deploy
turns it on. Recorded so the question is not re-opened without new evidence.

**Context.** After RRF fusion (`index/query.clj`), ordering — not recall — is the
remaining headroom: the FTS+graph floor already reaches the corpus ceiling on recall,
but the *first* result is often not the best one. A cross-encoder reranker scores each
(query, candidate) pair jointly and can repair that ordering. We built the stage behind
an inert seam (mirroring `index/embed`) and ran the real gold set OFF vs ON to decide on
evidence, not intuition.

**Decision.** Add `index/rerank.clj` + the `query/search` seam (pull a deeper pool from
fusion, reorder, truncate to `k`) and `bb eval:rerank-ab`, but **do not enable it**.
Inert by default (`SLAYER_RERANK_URL` unset → `rerank` is identity; search byte-identical
to today), error-safe on the read path (unreachable/malformed/timeout → log once, fall
back to fusion order; never throws — ADR-008/015), reorder-only (provenance carried
through untouched — ADR-003), query-time only (no store/schema change).

**Local spike, not TEI/Coolify (supersedes the brief's runtime choice).** The brief
assumed a TEI `/rerank` sidecar on the Coolify host; two facts redirected it:
- The Coolify host is a shared VPS that already OOMed TEI-CPU for the *embedder*
  (ADR-013) and could not meet a sub-second CPU cross-encoder budget. Wrong place to gate.
- The local **omlx** server already exposes a native `/v1/rerank` (Cohere-style:
  `{model, query, documents}` → `{results:[{index, relevance_score}]}`), so the spike
  needs zero new infra and runs on GPU. Model: `mlx-community/Qwen3-Reranker-0.6B-4bit`
  (`gte-multilingual-reranker-base` has no MLX build). omlx's causal-LM reranker engine
  needs a *standard* system+user chat template (it injects query/doc itself and splits on
  a sentinel); the repack's reranker-specific template (custom `query`/`document` roles)
  broke that — replaced locally with the generic Qwen3 template to make `/v1/rerank` work.

**Outcome (the acceptance artifact).** `bb eval:rerank-ab`, 23-query gold set (expect-fail
excluded), pool 50, OFF vs ON on the same `kb.db`:

| metric                | FTS-only OFF | ON    | Δ      | hybrid OFF | ON    | Δ      |
|-----------------------|--------------|-------|--------|------------|-------|--------|
| recall@10 (overall)   | 0.826        | 0.870 | +0.043 | 0.913      | 0.913 | +0.000 |
| recall@10 (EN / PL)   | 0.70 / 0.92  | 0.70 / 1.00 | — | 0.80 / 1.00 | 0.80 / 1.00 | — |
| recall@3 (overall)    | 0.652        | 0.870 | +0.217 | 0.783      | 0.826 | +0.043 |
| MRR (overall)         | 0.560        | 0.754 | **+0.194** | 0.654  | 0.723 | **+0.069** |
| MRR (EN / PL)         | 0.33 / 0.74  | 0.58 / 0.89 | +0.25 / +0.15 | 0.54 / 0.74 | 0.60 / 0.82 | +0.06 / +0.08 |
| added latency p95 (ms)| —            | **+5714** | — | —      | **+7408** | — |

**Verdict — quality strongly positive, latency disqualifying.** ΔMRR clears the +0.03 bar
by 2–6× and recall never regresses; the lift is largest on the weaker FTS-only baseline
(more ordering to fix) and concentrated in EN cross-lingual queries. But the 0.6B causal
reranker over the pool costs **+5.7–7.4 s p95 per query** — ~15× the 400 ms interactive
budget. (The absolute r@10/EN floors fail on *both* baselines with and without rerank:
the gold set has drifted below the ADR-010 milestone floors — an `eval:gate`
recalibration matter, orthogonal to this decision.)

**Consequences.** The seam stays, inert; stdio/FTS-only/hosted deploys are unaffected.
The quality result is compelling enough to revisit when the latency premise changes — the
blocker is the *model class*, not reranking: a true SequenceClassification cross-encoder
(single batched forward, not per-doc autoregressive yes/no) or GPU-batched serving could
plausibly fit the budget while keeping the lift. Until then, retrieval rides on
FTS+alias+graph(+vector) fusion as before.

**Risks.** Leaving disabled code in the tree: bounded by inert-by-default + the unit
tests (`test/prophet/rerank_test.clj`) that pin the identity/error-safe contract, so the
seam cannot silently change search.
