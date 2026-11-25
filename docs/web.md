# Web

A static Hugo site generated from the store: `bb web:build`. Output in `web/public/`.
`web/content/` is wiped and regenerated each time and is never edited by hand.

## Pages

| URL | Content |
|---|---|
| `/` | tagline, links to glossary and MOCs, node count per type |
| `/node/<id>/` | one node |
| `/glosariusz/` | all concepts by title, each with "used in N" |
| `/moc/` | facets with counts |
| `/moc/<facet>/` | nodes of the facet, grouped by type, sorted by title |

There are no taxonomy, RSS or sitemap pages.

## Node page

Badges for type, status and each MOC (linked), then the title, then:

1. **Observations**: bold date if any, text, and `↗` to the source at its commit.
2. **Related**: outgoing links grouped by relation.
3. **Referenced by**: incoming links with the relation.
4. **Local graph**: the node with `→` and `←` neighbours, as a list.
5. **Provenance**: refs as links, with the sha shortened to seven characters.

Empty sections are omitted. `[[ULID]]` in text becomes a link to that node.

## Appearance

- Single column, 56rem wide, system sans-serif 16px/1.6.
- Background `#fafafa`, text `#1a1a1a`, links `#2b6cb0`, thin `#e2e2e2` rules.
- Section headings are small, uppercase and muted.
- Pill badges: type violet, `draft` yellow, `current` green, MOC blue.
- Header: site name left, Glossary and MOCs right. Footer: "Derived view · files are
  the source of truth · every claim carries a source."
- Light theme only. No JavaScript.

## Visibility

`public` nodes go to the site. `internal` nodes are written to `web/content-internal/`,
which is not built or served.

## Known limits

- State and Definition are not shown.
- Links and backlinks on public pages can name internal nodes.
- `.badge.type-{ }` in the stylesheet is invalid CSS.
