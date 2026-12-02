# Synthesis

Fills the State section of nodes from their own observations: `bb synthesis:run`.

## Behaviour

Observations are copied, not rewritten. Each State line is `- [<ref>] <text>`, cut at
200 characters. A node that already has State is left alone, so re-running changes
nothing. Nothing is synthesized at query time.

| Type | Lines, in order |
|---|---|
| `experiment`, `axis` | up to 3 `result`, 1 `decision`, 1 `method` |
| `dataset`, `benchmark`, `concept` | 1 `definition`, up to 2 `meta` |
| other, or none of those kinds present | first 2 observations that are not `result` or `assessment` |

Within a kind, source order decides. Outside a type's plan, `result` and `assessment`
observations are never selected: their order is the order of rows in the source file,
so a benchmark with only measurements stays pending. Superseded observations are never selected.

A node with no observations stays pending. If a selected line's ref has no URL, the
node also stays pending and is counted as `:orphan`.

After the run every State line in the store is checked. A line without a ref, or with
a ref that has no URL, is printed and the command exits non-zero.

## Known limits

- The hosted pipeline does not run this step, so State is pending there.
- Rewriting a node in the store clears its State until the next run.
