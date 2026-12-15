# Nit ledger

Review findings that change no behaviour anyone can see and so do not block a merge. They are fixed in a sweep before
the next release tag. Must-fix and should-fix findings are never parked here: they are fixed before the PR that raised
them merges.

## The rule (home-control's, applied here 2026-12-15)

- **What counts as a nit:** a P2 finding a reviewer (Codex, Claude, a person) rates "nit" and that is style only:
  cosmetic naming, a log line, a test name weaker than its test, a stale comment, an equivalent mutant.
- **Nothing about behaviour is a nit.** A race, a torn read, an ordering edge, a test that can pass by luck of the
  schedule, a PIT survivor that points at untested behaviour, anything that can lose state, leak a credential or an
  identifier, or flake a build is fixed in its PR.
- **When one is found:** add it under "Open" in the same PR, with where it is and what to do.
- **The sweep:** one PR (or a few small ones), built and reviewed like any other change. Each item is fixed and
  ticked, or closed with a written reason (for example "equivalent mutant"). Nothing is silently dropped.

## Open

Nothing is open.

## Done

Nothing yet.
