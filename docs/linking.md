# Linking

Gives extracted nodes their ids and connects them.

## Ids

A node reuses the id already stored for its `source_key`. Otherwise the id is derived
from the `source_key`: 128 bits of SHA-256 as 26 Crockford base32 characters. The same
key gives the same id on any machine. Ids carry no timestamp.

## Link hints

Extractors may name a target, for example the dataset of an experiment. A hint
resolves when it equals a node's title, declared alias or title slug, ignoring case
and surrounding whitespace. On collision the earlier node wins. Unresolved hints
produce no link.

## Mentions

The title and observations of `experiment`, `dataset` and `axis` nodes are scanned for
names of other entities:

| Mentioned type | Relation |
|---|---|
| `benchmark` | `uses-benchmark` |
| `dataset` | `uses-dataset` |
| `model` | `base-model` |

A name matches as a whole token of at least three characters, ignoring case and
diacritics (`LLMzSzŁ` = `llmzszl`). Nodes do not link to themselves.

Other relations: `derives-from`, `measured-by`, `uses-recipe` from hints, and
`mentions`, `defined-by` from the glossary (`mentions` also from log rows).

## Known limits

- Matching is exact. Spelling variants need an alias.
- A name shared by a dataset and a benchmark links to whichever came first.
