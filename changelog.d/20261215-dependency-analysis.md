### Build — Dependency analysis fails the build

`maven-dependency-plugin:analyze-only` now runs at `verify` with `failOnWarning`, as in home-control. Every library the
code uses is declared in the pom, test libraries are declared one by one instead of through Boot's test starters, and
logging is runtime scope. `spring-boot-starter-validation` is removed: nothing used it. The few runtime-only artifacts
the analysis cannot see are listed by exact name with a reason (owner-approved 2026-12-15).
