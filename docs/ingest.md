# Ingest

Reads a source repository and produces nodes for the store.

```sh
bb ingest:repo <repo-path> <config-name>
```

`bb ingest:sources` ingests every repository listed in `resources/sources.edn`. Each
entry names its config and git URL, optionally a `:branch` (default `main`) and a
`:dir-env`: an environment variable pointing at an existing local clone. Without one,
the clone lives in `$PROPHET_SOURCES_DIR` (default `~/.cache/prophet/sources`)
under the config name. A missing clone is cloned; a present one is fast-forwarded, and
the command stops if it cannot. `bb dev:reingest` then also runs glossary, synthesis and
the index rebuild.

## Source config

Everything specific to a source is in `resources/sources/<config-name>.edn`. An
unknown name is an error. `bb fitness:sources` fails if a source name appears in
`src/`.

| Key | Meaning |
|---|---|
| `:shortname` | Prefix of `source_key` and provenance refs; default is the config name |
| `:github` | `org/repo` used to build source URLs; optional |
| `:kind-rules` | Ordered `[glob kind]` pairs; the first match wins |
| `:json-specs` | Field mapping per JSON path |
| `:records-specs` | Grouping, record key and observations per JSONL path |

Files that match no rule are skipped. `:code` and `:data` are recognized but produce
nothing.

## RawItem

Adapters hand over this shape and nothing source-specific beyond it.

```clojure
{:id :source :ref :kind :title :body :meta :content-hash :fetched-at}
```

`:ref` is `git:<shortname>@<sha>:<path>`. `:meta` carries `:repo`, `:sha`, `:path`.

## Extractors

| kind | Output |
|---|---|
| `json` | One node per record, fields mapped by `:json-specs` |
| `records` | One node per group of JSONL rows; each row is a `result`, what the source says about it an `assessment` ([store.md](store.md)) |
| `leaderboard` | Observations attached to the benchmark with a matching title or alias |
| `doc` | One `source` node per markdown file. Title is the frontmatter title, H1 or file name. The lead paragraph becomes a `definition` observation; each H2/H3 becomes one |
| `page` | One node per file; type and MOC come from `content/<section>/` |
| `card` | One typed node per file; default type `dataset` |
| `log` | One `experiment` node per JSONL row |
| `config` | One `recipe` node per YAML file; TOML is skipped with a warning |

A markdown section becomes a single line. Tables keep their cells, fenced code keeps
its lines.

### JSON observation mapping

Each `:observations` entry has a `:kind` and one mode:

| Mode | Produces |
|---|---|
| `:field` | one value |
| `:fields` | several values in one line; skipped if the first is empty |
| `:path` | one nested value |
| `:path` + `:each :kv` | one observation per map entry, source order |
| `:field` + `:roll :kv` | a whole map in one line, sorted `:val-desc` or `:key-asc` |
| `:path` + `:pick :last-y` | last y of `[x y]` points |
| `:path` + `:each :row` | one observation per matrix row, paired with `:cols-field` |

Nulls, blanks, dashes and `n/a` produce nothing. Long text is kept verbatim.

## Re-ingest

Every run reads the whole tree. An unchanged commit is a no-op. The result is printed
as a tally: `:created`, `:updated`, `:unchanged`, `:attached`, `:orphans`.

## Known limits

- A new upstream commit rewrites every node, because the sha is in the provenance.
- Nodes whose source file disappeared are not archived.
- `changed` on the adapter protocol has no caller.
- `page`, `card`, `log` and `config` put description text straight into State,
  without a ref. The slayer config uses none of these kinds.
