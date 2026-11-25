# Store

The note store under `kb/`: one markdown file per node, YAML frontmatter plus body.
It is not committed; it is built from sources.

Path: `kb/<type>/<title-slug>-<last 8 of id>.md`, set when the note is created. A later
title change keeps the file.

## Node

```yaml
---
id: 02ZWYYGV9RJBABGTXGGTCCWPGJ
type: benchmark
title: LLMzSzŁ
status: current          # current | superseded | draft | archived
superseded_by: null
moc: [ewaluacja]         # facets used by the web and whats_new
tags: [pl, eval]
visibility: public       # public | internal
source_key: slayer:public/data/benchmarks.json#llmzszl
aliases: [llmzszl, LLMzSzŁ]
provenance:              # at least one
  - {source: git, ref: "git:slayer@<sha>:public/data/benchmarks.json#llmzszl"}
links:                   # relation -> node ids
  uses-dataset: [...]
content_hash: "sha256:..."
updated: 2026-06-17T14:02:00Z
---

## Definition (draft — grounded in the provenance below)   # only when present

## State (synthesized — claims only from the observations below)

## Observations (append-only; every line carries a ref)

- 2026-06-17 [git:slayer@<sha>:<path>#<id>] {result} LLMzSzŁ: 65.0
```

Types in use: `bb stats`. Absent State shows `_pending synthesis_`.

## Observation line

`- <date>? [<ref>] {<kind>}? <text>`

Kinds: `result`, `assessment`, `decision`, `method`, `config`, `meta`, `link`,
`definition`.
Observations from prose have no kind. Observations are read only from their own
section, never from State.

A measurement also carries its fields, on an indented line as JSON with sorted keys. A
field the source leaves empty is `"unknown"`. A replaced measurement names the ref that
replaced it:

```
- [git:lab@<sha1>:results.jsonl#piqa/m1/acc] {result} m1: acc 0.5
  data: {"metric":"acc","model":"m1","n":100,"value":0.5}
  superseded_by: git:lab@<sha2>:results.jsonl#piqa/m1/acc
- [git:lab@<sha2>:results.jsonl#piqa/m1/acc] {result} m1: acc 0.6
  data: {"metric":"acc","model":"m1","n":100,"value":0.6}
```

What the source says about a measurement is an `assessment`, not a field of the
`result`. Its ref is the ref of what it assesses plus `/assessment`: the measurement's,
or the benchmark's when it covers all its measurements. It has `data` and is replaced
like a measurement. A changed assessment leaves the measurement current, and a changed
measurement leaves the assessment current:

```
- [git:lab@<sha1>:results.jsonl#piqa/assessment] {assessment} piqa: CodeSOTA verified
  data: {"codesota_status":"verified"}
- [git:lab@<sha1>:results.jsonl#piqa/m1/acc/assessment] {assessment} m1 acc: review ok.
  data: {"review_flag":"ok","review_notes":[]}
```

Lists in `data` are joined with `; ` in the text. A measurement's assessment is written
even when there is nothing to flag.

## Writing a node

1. Existing observations are kept and new ones appended. Two observations are the same
   when ref (ignoring the commit sha), date and text match; the newer ref is kept.
   With `data`, they are the same when ref and data match. Different data under the same
   ref marks the older one `superseded_by` the newer; it is not changed afterwards.
2. An existing Definition is kept when the new version has none.
3. `content_hash` covers type, title, status, provenance, links, moc, tags, aliases,
   definition and observations. If it is unchanged, nothing is written.
4. Otherwise the file is written and `updated` set to now.

The hash is taken over a normalized form, so a freshly extracted node and the same
node read back from disk hash alike: keywords become names, sequences become vectors,
maps are sorted, empty strings become nil.

## Provenance refs

`git:<shortname>@<sha>:<path>#<anchor>` renders as a GitHub blob URL at that commit
when the source config has `:github`. The anchor is kept for markdown files and for
line anchors (`L12`). `web:` and `http` refs render as their URL. Anything else has no
URL; the raw ref is still shown.

## Known limits

- A measurement that disappears upstream stays current.
- Search, the web and the glossary treat superseded observations like any other.
- Rewriting a node drops its State; `bb synthesis:run` restores it.
- The sha is part of `content_hash`, so any upstream commit updates every node.
