### Changed — Merge rules and engineering standards now match home-control's

A PR merges only with CI green, Codex 👍 on the exact head and no unresolved thread (and, once SonarCloud is added,
zero open issues). Thresholds and suppressions are never lowered or added without the owner. Behaviour findings are
fixed in their PR; only style-only nits go to the new `docs/NITS.md`. Stale "private repo" statements are fixed.
