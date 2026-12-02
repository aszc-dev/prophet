# Glossary

Derives `concept` nodes from the rest of the store: `bb glossary:build`.

## Which terms become concepts

Terms come from:

- tags,
- titles and aliases of benchmarks, datasets, models and axes,
- CamelCase words, acronyms of three or more capitals, and hyphenated words in titles
  and observations. Text in backticks is ignored. A word in capitals counts as an
  acronym only if more nodes write it in capitals than write it otherwise, so
  emphasis (`MOŻNA`, `PROVENANCE`) is not an acronym.

A term needs at least three characters and at least two nodes using it. A hyphenated
word that is not also a tag, entity, CamelCase word or acronym additionally needs a
node that defines it. Spellings differing only by case or diacritics are one term; the
form with the most capitals is displayed.

## What a concept contains

- `defined-by`: entities with that name, and nodes whose title contains it.
- `mentions`: those, plus nodes tagged with it or naming it.
- Observations: the `definition` observations of its defining nodes, with their refs.
  With none, the concept is pending; `bb stats` counts these.
- Provenance: up to eight refs, defining nodes first.
- Status `draft`, MOC `glosariusz`.

Concepts are never derived from other concepts.

## Terms that stop qualifying

A concept with a Definition is archived. One without is deleted, since it is fully
derivable.

## Written definitions (optional)

`bb glossary:define` asks a local chat model (`SLAYER_CHAT_URL`, `SLAYER_CHAT_MODEL`,
`SLAYER_CHAT_API_KEY`) for one or two sentences based only on passages from the linked
nodes. The answer is kept only if the model reports it as grounded, it is at most 400
characters and cites only refs it was given. Existing definitions are never
regenerated. Without an endpoint nothing happens.
