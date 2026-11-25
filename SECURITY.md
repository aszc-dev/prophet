# Security Policy

## Reporting a vulnerability

Please report security issues privately to **kontakt@aszczepanski.pl**. Do not
open a public issue for a vulnerability. Include a description, reproduction
steps, and the affected commit. Expect an initial response within a few business
days.

## Scope notes

- **Public exposure.** Prophet serves a public MCP endpoint and a static web build.
  The MCP surface is read-only (five tools; no write tools) and open by
  default. The server itself does no rate limiting; bearer auth and an `Origin`
  allowlist are available via `MCP_AUTH_TOKEN` and `MCP_ALLOWED_ORIGINS`.
- **Corpus contents.** The `kb/` note store can contain data lineage and source
  URLs. The posture is code-only: `kb/` is built on the deploy host from
  its source repo and is not redistributed by this repo.
- **Secrets.** No credentials belong in the repo. A `gitleaks` pre-commit hook
  scans staged changes; embedder endpoints and keys are read from the
  environment (`SLAYER_EMBED_*`), never committed.
