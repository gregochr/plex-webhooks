# Development, gates and CI

What runs where, and how to run it yourself. Ported from goldenhour's `dev-and-testing.md` on 2026-11-07 and adapted
to this single-module, database-free app (the repo is public). Its standards are home-control's (`CLAUDE.md`,
"Engineering standards"); the gates still to be added are listed under "Uplift status". When you change a gate or a workflow, update this file in the
same PR.

## Local setup

- JDK 25 is the target (`maven.compiler.release` 25; CI uses Temurin 25). Older JDKs cannot build it.
- Copy `src/main/resources/application.properties.example` to `application.properties` (git-ignored).
- `CINELIGHT_ADMIN_PASSWORD` sets the admin password (dev fallback `changeme`).
- `./mvnw spring-boot:run` starts the app; the React dashboard is `GET /`. See "The frontend" below.
- Lights go through home-control's `hue-service`: set `hue.service-url`, `hue.group` (`rooms/<key>`) and the scene keys
  (`hue.start-scene`, `hue.stop-scene`, from its `GET /v1/catalogue`). Tests never reach a real service.

### Moving an existing install to hue-service

- Delete the old `hue.hub-address`, `hue.hub-id` and `hue.application-key` lines from `application.properties`: they
  are no longer read.
- Turn the movie scrobble rule on (`plex.movie-scrobble-enabled=true`, or the dashboard switch). The credits event is
  the one that fades the room back to how it was; with it off the film ends with the room still dim. CineLight logs a
  warning at start-up when Hue is on and the rule is off.
- Set `hue.service-url`, `hue.group` and the two scene keys; the scenes must belong to that group (a warning in the
  log says when they do not).
- A restart of CineLight during the credits forgets that the restore was started; the fade itself continues in
  hue-service.

## Project layout

```
src/main/java/gregochr/
├── Main.java
├── homecontrol/      HomeControlHue, the client of home-control's hue-service
├── lights/           PlaybackLights (what the lights do per Plex event), LightingSettings, LightingStartupCheck,
│                     DaylightGate + DaylightSettings + DaylightRules + SunTimes (the daylight gate and its one set of
│                     validity rules; SolarSunTimes wraps solar-utils)
├── commands/         PlexEvent, PlexOutcome, PlexMediaType, PlexCommandConfig*, the vocabulary of a command;
│                     execution/ (PlexCommand, PlexCommandFactory: running one command against the lights)
├── controllers/      PlexController (POST /plex), ConfigController (/api/config/**), ConfigSectionsController (/api/config/sections),
│                     SseController (GET /api/events), DebugController (POST /api/debug/{command}),
│                     PlaybackController (GET /api/playback/history, /now), GlobalExceptionHandler,
│                     hue/ (/api/hue/**, HueConfig, HueSceneCatalog + /api/hue/scenes), dirigera/ (/api/dirigera/status)
└── services/         ScheduledTaskManager, config/ (ConfigService, PropertiesRepository, IntervalSettings,
                      ConfigurationView* formatting, SensitiveKeys, SecurityConfig), config/view/ (the settings API:
                      ConfigurationViewService, ClientConfigService, ConfigSectionsService), database/ (the settings
                      mirror and its repositories, DatabaseReadyListener, SqlErrors), events/ (PlaybackService, the one
                      execute → record → broadcast pipeline; PlaybackHistory, PlexPayloadSanitizer), events/model/
                      (PlaybackEvent, NowPlaying), plex/dto/, sse/ (SseService, SseClient)
```

Tests mirror this layout under `src/test/java`. The direction between these packages is a build rule (see "Architecture
rules" below): each layer uses only the ones under it. The React app lives in `frontend/` (see below); its build output goes
to `target/classes/static`.

## The frontend (`frontend/`)

Vite + React 19, JavaScript + PropTypes, the "Classical" design system (`src/styles/classical.css` is the handover's
`styles.css` with only its Google Fonts `@import` removed; the fonts are self-hosted through `@fontsource`). Versions
in `package.json` are exact; `package-lock.json` is committed.

```bash
cd frontend
npm ci                    # install exactly what the lock says
npm run dev               # Vite dev server; proxies /api and /plex to localhost:8080 (run spring-boot:run too)
npm run lint              # ESLint (jsx-a11y; dangerouslySetInnerHTML and innerHTML are errors), 0 warnings
npm test                  # Vitest + Testing Library
npm run test:coverage     # the same, with the floor: 99% lines / 96% branches in every file of src/ (`perFile`)
npm run format            # Prettier
npm audit --audit-level=high
```

- **Maven builds it.** `frontend-maven-plugin` (Node 22, downloaded into `target/`, no system Node needed) runs
  `npm ci` and `npm run build` at `generate-resources`. Vite writes to `target/classes/static` with
  `emptyOutDir: false` (Maven copies `favicon.svg` and the logos there). `clean verify` therefore builds the SPA.
- **`-Dfrontend.skip=true`** (pom property `frontend.skip`, which feeds every goal's `<skip>`) skips all of it: use it
  for the inner Java loop. `pitest.yml` passes it. Java tests never need the SPA: the "SPA at
  `/`" test serves the fixture `src/test/resources/static/index.html`.
- **How it ships.** There is no boot jar (no `spring-boot-maven-plugin`); the app runs through
  `./mvnw spring-boot:run`, which serves `target/classes/static`. So a build without `-Dfrontend.skip` and without
  `clean` is all it takes for `GET /` to show the SPA. (Without `clean`, old hashed files linger in `assets/`; harmless.)
- **Serving.** `GET /` is the static `index.html` (Boot's welcome page). There is no server-side template engine
  (Thymeleaf was removed in PR 3c); `GET /classic` is a 404.
- **Admin writes.** `apiWrite()` (`src/api/http.js`) always sends `X-Requested-With: XMLHttpRequest`, so Spring's HTTP
  Basic answers a bare 401 with no `WWW-Authenticate` (`SecurityConfigTest` pins this) and the browser's own prompt
  never appears. A `<dialog>` takes the login; credentials live in memory only. Requests without the header (curl)
  still get the Basic challenge.
- **Data.** `useCineLight()` (`src/state/`) seeds from the GET endpoints, then follows one `EventSource`
  (`message`, `now-playing`, `config`, `hue-status`, `dirigera-status`, `heartbeat`), reconnecting with backoff and
  re-fetching history and now-playing after a reconnect.
- **Views.** `components/Theater.jsx` and `components/Rules.jsx` render from that state; `App.jsx` picks one with
  `resolveView`. Pure logic lives in `src/lib/` (`rules.js` group state and toggles, `scenes.js` cycle order,
  `format.js` titles and clocks, `outcomes.js` plain-word outcome labels) and is unit-tested. Scene and rule edits go
  through `state/useConfigActions.js`: optimistic (`config-local`), rolled back (`config-rollback`) if the write
  fails or the login dialog is cancelled. The phone layout is chosen in JavaScript (`useNarrow`, the 768px query), so
  tests switch width by stubbing `matchMedia` (`stubWidth` in `src/test/fixtures.js`). With no scene catalog (no Hue
  bridge) the scene buttons show the configured id or "Not set" and cycling is disabled.

## The gate: `./mvnw clean verify`

Gate on the exit code. In order:

0. **maven-enforcer** (`enforce-toolchain`, at `validate`): Java 25 or newer, Maven 3.9 or newer,
   `requireUpperBoundDeps` (dependency convergence) and `banDuplicatePomDependencyVersions`.
1. **Checkstyle** 13 at `validate` (seconds): `.checkstyle/checkstyle.xml`, Google style with 4-space indentation.
   `IllegalImport` bans Jackson 2 (`com.fasterxml.jackson.databind`/`.core`) in the app's code.
   Size and complexity limits, home-control's values exactly, all failing and covering test sources too: method
   length 60, cyclomatic complexity 12, NPath 200, class fan-out 25, 7 parameters, file length 500, and
   `MissingOverride`. Split a class or extract a method rather than raise a limit.
   Javadoc: every public type, method and constructor in `src/main` needs a real Javadoc (`MissingJavadocType`,
   `MissingJavadocMethod`; bean getters and `@Override` methods are exempt), and any `@param`/`@return` written
   must be valid. `src/test` is exempt from the missing-Javadoc checks only, through
   `.checkstyle/checkstyle-suppressions.xml`.
2. **Tests**: every test; none makes a live network call. Tags: none = unit,
   `integration` = Spring context or several real components (no network),
   `postgres` = runs against embedded PostgreSQL 16 (`io.zonky.test:embedded-postgres`, one server per JVM,
   `gregochr.support.EmbeddedPostgresSupport`). No Docker is needed, so these run in the gate on the Mac and in CI.
   Never replace them with H2. They are excluded from PIT (see below), so keep database logic behind
   `PlaybackEventRepository` and test it with `FakePlaybackEventRepository`.
3. **JaCoCo** (`check` in `verify`, report at `test`; `target/site/jacoco/`):
   - every class **95% line, 90% branch**, with **no exceptions** (the last overrides were removed in Phase 2,
     2026-11-07). If a class genuinely cannot reach the bar, an override at its measured figure needs an XML
     comment naming the exact unreachable line and why, as goldenhour does; never exclude a class from checking;
   - a bundle rule (95% line, 90% branch, `jacoco.line.coverage.minimum` and `jacoco.branch.coverage.minimum`) is
     the backstop.
   - A class with no branches has no branch ratio, and JaCoCo skips that counter.
4. **Dependency analysis** (`maven-dependency-plugin:analyze-only`, `failOnWarning`, at `verify`): every library a class
   uses is declared in the pom (no leaning on a starter), nothing declared is unused, and a library only tests use is
   not compile scope. The ignore list names exact runtime-only artifacts (starters, the Postgres driver, Flyway's
   Postgres module, the embedded-postgres binaries, the JUnit engine and launcher, MockMvc's JSON libraries), each with its reason in the pom;
   approved by the owner on 2026-12-15, as in home-control's ADR-0026. Adding to it needs the owner's say-so: a
   library a class uses is declared, not listed. Test libraries are declared one by one, with no aggregate starter.
5. **Architecture rules** (ArchUnit, plain JUnit tests in `src/test/java/gregochr/architecture`, so they run with the
   tests): a layered architecture over the packages (each layer uses only the ones under it, and a class in a package
   no layer lists fails the build), no package cycles (one slice per package, root package included), no standard
   streams, generic exceptions, `java.util.logging` or field injection, the wall-clock rules (no `now()` on a
   `java.time` class, no `System.currentTimeMillis`/`nanoTime`, no length of time from two readings: the time comes from
   the injected `Clock`), and test rules (no sleeping, parking, Mockito `any*` matcher or lenient mock). `RuleBitesTest`
   shows each rule rejecting a violator in `src/test/java/archfixtures`. Adding a package means editing
   `LayersArchitectureTest`: a new layer and who may use it. No freezing, no suppressions, no empty-rule allowance.
   Home-control's ADR-0026 is the model.
6. **SpotBugs + FindSecBugs**, threshold High, `effort` Max, `spotbugs-exclude.xml`. The engine version is
   `spotbugs.version` (4.10.5), separate from the plugin's: an engine older than the class-file version cannot read
   the classes.

Changed-lines coverage is CI-only (PRs): see below. To reproduce it locally after `verify`:

```bash
pip install diff-cover==10.0.0
diff-cover target/site/jacoco/jacoco.xml --src-roots src/main/java --compare-branch=origin/master --fail-under=90
```

The report must show real percentages. "No lines with coverage information" on a diff that touches
`src/main/java` means the path mapping is wrong, and CI fails it.

## Merge rules and standards

A PR merges (squash, `--match-head-commit`) only when, on its exact head: CI is green; Codex has given 👍; no review
thread is unresolved; and, once SonarCloud is wired in, it shows zero open issues (code smells included). Never lower
a threshold or add a suppression or exclusion without asking the owner. Behaviour findings are fixed in their PR;
only style-only nits go to `docs/NITS.md`, and they are swept before a release. Tests are deterministic, PIT survivors
that point at untested behaviour are killed, and foundational PRs get two independent review lenses before they open.
The rules in full are in `CLAUDE.md` and `AGENTS.md`.

## Uplift status (to home-control's bar, started 2026-12-15)

| Gate | Status |
|---|---|
| Per-class JaCoCo 95/90, SpotBugs + FindSecBugs, changed-lines coverage, frontend lint and coverage | Live |
| Merge rules, nits ledger | This file, `CLAUDE.md`, `AGENTS.md`, `docs/NITS.md` |
| CodeQL, OWASP Dependency-Check in CI, Dependabot for Docker | Uplift PR 2 |
| actionlint, hadolint, yamllint, Prettier check | Live (uplift PR 3) |
| maven-enforcer, bundle coverage 95/90 | Live (uplift PR 4) |
| `maven-dependency-plugin:analyze-only` (failOnWarning) | Live (uplift PR 5); the exact-artifact ignore list for runtime-only dependencies was approved by the owner on 2026-12-15 |
| Checkstyle size and complexity limits (method length, cyclomatic, NPath, fan-out, parameters, file length, `MissingOverride`) | Live (uplift batch 2, 2 of 5); three main methods were extracted and three test classes split behind shared fixture bases |
| Checkstyle Javadoc on all public types and methods in `src/main` | Live (uplift batch 2, 3 of 5); about 140 comments written, tests exempt |
| PIT on pull requests with STRONGER mutators, same scope as the weekly run | Live (uplift batch 2, 4 of 5); about 40 tests added to kill survivors, threshold still 98 |
| Frontend per-file Vitest floor (99/96) and Stryker (break 83) | Live (uplift batch 2, 5 of 5); Stryker runs weekly, not on every PR (about 40 minutes) |
| ArchUnit: layers, cycles, coding, wall-clock and test rules | Live (uplift batch 2, 1 of 5); fixing the first run moved classes between packages (see the changelog entry) |
| SonarCloud | Not yet set up; needs the owner to create the project and `SONAR_TOKEN` |

Each PR in the table updates its row when it merges.

## Other runs

| What | Command | Where it runs |
|---|---|---|
| PIT mutation testing | `./mvnw -Ppit test-compile pitest:mutationCoverage -Dfrontend.skip=true` | On every PR as the required check "Mutation testing (PIT)" (CI jobs `mutation-shard` and `mutation`) and weekly (`pitest.yml`), both with the `pit` profile: the STRONGER mutator group, 4 threads, ArchUnit tests left out. PIT 1.30.2 with pitest-junit5-plugin 1.2.3. Threshold 98 (`pitest.mutation.threshold`), unchanged. Scope: commands, services, controllers, homecontrol and lights. Measured on 2026-12-15: 98% (1030 of 1050 killed), about 11 minutes locally. Headroom is a single mutant: a new survivor is a test gap until shown equivalent, so kill it with a test rather than lower the threshold. The 20 survivors left are equivalent or only differ under a thread race (for example `FileChannel.force`, the second half of a `compareAndSet` in a rate-limited warning, a redundant shortcut in `SensitiveKeys`). `postgres`-tagged tests, `PostgresPlaybackEventRepository`, `PostgresSettingsRepository` and `PlaybackDatabaseConfig` are excluded from PIT (D2, D3): keep logic out of them. Narrow with `-Dpit.targetClasses='gregochr.services.sse.*'`. |
| OWASP Dependency-Check | `./mvnw dependency-check:check` (needs `NVD_API_KEY`) | Fails on CVSS ≥ 7; suppressions in `owasp-suppressions.xml`. Moving into CI as `security-scan.yml` (uplift PR 2); until that merges it is not in CI. |

## CI workflows (`.github/workflows/`)

### `ci.yml` (every PR against any base, push to `master`, manual dispatch)

- **Detect docs-only change**: `git diff --no-renames --name-only` between the PR's base and head. If every path is
  `*.md` or under `docs/`, the build job skips its steps but still reports success. Fail-safe: not a PR, an empty
  diff or any error means the full build runs. `--no-renames` stops a rename into `docs/` from hiding deleted code.
- **Build, Test & Coverage**: `./mvnw clean verify` (which also builds the SPA, see "The frontend"), then on PRs `diff-cover` at 90% of changed lines with a step
  summary. Uploads the JaCoCo and SpotBugs reports. Check names are stable: the auto-merge workflow reads them.
- **Frontend mutation testing** (`stryker.yml`): Stryker over `frontend/src` with the Vitest runner
  (`npm run test:mutation`), break threshold 83 in `frontend/stryker.config.json`. The weekly and manual runs are
  full (about 40 minutes, `--incremental --force`, which also refreshes the result in the Actions cache). A PR that
  touches `frontend/` runs `--incremental`: it restores the newest cached `reports/stryker-incremental.json` and
  re-tests only the mutants whose code or tests changed. The cache key hashes the lockfile, `package.json`, the Vitest and Stryker configuration and `src/test/**`,
  because Stryker cannot see a change in those: when one changes the PR run is a full one.
- **Frontend, Lint & Test** (job `frontend`): Node 22, `npm ci`, `npm run lint` (0 warnings), `npm run test:coverage`
  (99% lines / 96% branches in every file), on PRs `diff-cover` at 90% of changed `frontend/src` lines, and
  `npm audit --audit-level=high`. lcov `SF:` paths are relative to `frontend/` but diff-cover resolves them against
  the repo root, so the step prefixes `SF:` with `frontend/` and runs from the root (otherwise it silently matches
  nothing). Anything under `frontend/` counts as code for the docs-only detection, even a `.md`.
- PR runs are cancelled by a newer push; `master` runs never are.
- There is no PR filter on base branch, so stacked PRs get CI too.

- **Lint — workflows, Dockerfile & YAML** (job `lint`, pinned tools, the same as home-control's): `actionlint`
  (`rhysd/actionlint:1.7.12`), `hadolint` (`hadolint/hadolint:v2.15.1`, no ignores) over `Dockerfile`, and
  `yamllint --strict .` (yamllint 1.38.0, `.yamllint.yml`: 120 columns). Reproduce locally with the same
  containers, or `pip install yamllint==1.38.0`. Run yamllint without `frontend/node_modules` present (CI has none),
  for example `yamllint --strict .github docker-compose.yml .yamllint.yml src`. ShellCheck stays in the build job.
  The frontend job also runs `npm run format:check` (Prettier).
- The same job also runs `shellcheck` over `release.sh` and `scripts/`, the script fixture tests
  (`scripts/tests/*-test.sh`, with `docker` and `curl` faked on `PATH`), and `scripts/docker-build-test.sh`.
  That script writes a marker `application.properties`, builds the image and fails if the marker is inside it,
  so no settings file or `.env` can ever be baked into an image.
- `ci.yml` is also a reusable workflow (`workflow_call`): `deploy.yml` runs the same gate on a release tag.

### `pitest.yml` (weekly Monday, manual dispatch)

Calls `ci-failure-issue.yml` on `failure` **or** `cancelled` (a timed-out job ends as cancelled).

### `ci-failure-issue.yml` (reusable)

Opens one issue per failing scheduled workflow, labelled `ci-failure`; later failures comment on it. Close it once
the workflow is green; the next failure opens a new one.

### `dependabot-auto-merge.yml`

There is no branch protection yet, so GitHub's native auto-merge cannot wait for CI. This
workflow is the gate:

1. **Label** (on the Dependabot PR event): `dependabot/fetch-metadata` decides the update type. Minor and patch
   get `automerge-ok`; anything else has it removed.
2. **Merge** (when CI completes successfully for a Dependabot PR), one merge at a time, and only if:
   - the PR is open, from Dependabot, against `master`, labelled `automerge-ok`, and its head is the commit CI ran
     on;
   - every check-run on that commit is complete, `Build, Test & Coverage` succeeded and none failed;
   - **CI ran against the current `master`**. Otherwise two PRs, each green against an older `master`, could land a
     combination nobody built.

   It then squash-merges pinned to the head commit and dispatches `ci.yml` on `master`, because a merge made with
   `GITHUB_TOKEN` starts no push workflows.

⚠️ Dependabot rebases a PR by itself only when it conflicts. A green PR skipped for a stale base waits until
someone comments `@dependabot rebase` on it (a comment from a workflow's bot token is ignored by Dependabot). Majors
are always merged by hand.

### Dependabot (`.github/dependabot.yml`)

Maven, npm (`/frontend`) and GitHub Actions, weekly on Monday; Spring and log4j updates are grouped. It labels PRs `dependencies` and
`github-actions`.

## Release and deploy

Ported from goldenhour on 2026-11-07; the design and its reasons are in `deploy-plan.md`.

- **Only the owner releases:** `./release.sh` on an up-to-date, clean `master`. It shows the commits since the
  last tag and asks one question, the version (the first release offers `1.0.0`). Then it folds `changelog.d/`
  into `CHANGELOG.md` through a docs-only PR. It merges that PR only after `Build, Test & Coverage` has passed
  **and** Codex has given 👍 on its head commit, waiting up to 20 minutes (then merge it by hand). It tags,
  pushes, and watches the Deploy run, with a bell and a macOS notification. Sessions never tag.
- **`deploy.yml`** (on a `v*` tag):
  1. CI runs.
  2. The image is built and pushed to `ghcr.io/gregochr/cinelight:{latest,<version>}`.
  3. "Deploy to Production" runs on the **self-hosted runner on `dockermacmini`**. It checks the tag out there;
     the host has no clone.
  4. An issue is opened on failure.

  Deploys never run in parallel (group `cinelight-deploy`). GitHub keeps only the newest waiting run, so a
  tag pushed while an older one is still waiting replaces it: the newest tag is what ships.
- **On the host:** `~/cinelight/` holds `docker-compose.yml` (copied from the tag) and `.env` (owner-held:
  `CINELIGHT_ADMIN_PASSWORD`, `CINELIGHT_UID`, `CINELIGHT_GID`). `~/cinelight-data/config/application.properties`
  is the live settings file, bind-mounted as a directory at `/config`. `~/cinelight-data/releases/<version>/`
  holds the rollback manifest (the outgoing image digest, a 0600 copy of the settings and, from D2, a 0600
  `pg_dump` of the `cinelight` database with its state: `db=dump`, `db=none` or `db=unavailable`).
- **Playback history database (D2):** the `cinelight` database and role in the shared `utils-pg`, created once by
  `scripts/utils-pg-bootstrap.sh` with `CINELIGHT_DB_PASSWORD` from `.env`. The container joins `apps-net`
  (external). With no `spring.datasource.url` (development) there is no database at all and history is memory-only.
  With one that is down, the app starts anyway, retries the Flyway migration every 30 s and stores nothing until it
  succeeds; the Plex webhook never waits on the database. Rows older than 90 days are deleted daily.
- **Settings file:** the container sets `SPRING_CONFIG_IMPORT=file:/config/application.properties` and
  `CINELIGHT_CONFIG_FILE`. `PropertiesRepository` then reads and writes that file atomically, keeping its
  permissions. Without `cinelight.config-file` (development) it uses the classpath file as before. A missing file
  stops startup with the path in the message.
- **Health:** `GET /actuator/health/container` (`ping` only, so a Hue, DIRIGERA or database outage never restarts
  the container). `GET /actuator/health/database` is the database (set in compose only); `prod-health.sh` warns
  when it is not UP. Every other `/actuator` path is denied. `scripts/prod-health.sh` checks compose health, that
  endpoint and `GET /`, and only warns if the Hue bridge is unreachable. `prod-health.yml` runs it daily on the
  runner, with an off-box watchdog.
- **Settings copy (D3):** a non-credential copy of the settings file lives in the `setting` table, with every
  change in `setting_change` (`initial`, `dashboard` or `sync`). `SettingsMirror` reconciles the **whole file**
  into it within 5 s of a dashboard save and whenever the database becomes ready, so the copy always equals the
  file. It never writes the file and never feeds settings back. Credentials (`SensitiveKeys`) and every
  `spring.datasource.*` key are never stored. An empty settings file is never reconciled, so the copy is not wiped.
  `scripts/settings-export.sh` (owner only, on the host; **never from a workflow**, because the logs are public)
  prints the copy as `key=value`, or the last N changes with `--changes N`.
- **Rollback:** `scripts/rollback.sh <version>` pins the previous digest in `docker-compose.override.yml` and
  restores the settings copy. `--restore-db` (never the default: it discards history written since the release)
  also drops and recreates the `cinelight` database and restores that release's dump, before the settings; it
  refuses when there is no checked dump, and on a failed restore it stops before starting the old image. A deploy refuses to run while that pin exists:
  delete it to roll forward.
- **Self-hosted runner rule (public repo):** a `runs-on: self-hosted` job runs only on a tag push, `schedule` or
  `workflow_dispatch`, never on a PR or comment trigger.
- **Not yet proven on the host.** The image was built only in CI, because the planning Mac has no Docker. The
  first release is the first real deploy, so watch it.

## Backups of `utils-pg` (phase B)

All the databases in the host's shared `utils-pg` (wainwrights, and cinelight from D2) are backed up from this
repo. The design is in `deploy-plan.md`, section B.

- **Nightly:** the `utils-pg-backup.timer` runs `ops/utils-pg/backup.sh` at 02:30 (Europe/London) as `gregochr`.
  Each database gets a `pg_dump -Fc` that is read end to end by `pg_restore -f /dev/null` before it counts, plus
  a globals dump without passwords. Dumps go to `~/backups/utils-pg/{daily,weekly,globals}/` (mode 700), with 7
  daily and 4 weekly kept per database. A marker records each database's exact row count. An empty list of
  databases, or one without `wainwrights`, fails the run. Optional off-box copy: `OFFBOX_DEST` in
  `~/.config/utils-pg-backup.env` on the host only.
- **Daily restore check:** `utils-pg-backup-verify.yml` (07:30 UTC, self-hosted) runs `ops/utils-pg/verify.sh`.
  It checks that the installed scripts match the repo, that each dump is under 26 hours old, and that the list
  of databases matches the server. It then restores every database into a capped, RAM-backed scratch container
  (`VERIFY_TMPFS_SIZE`, default 2g) with no network, and requires at least 90% of the live row count. It
  prints only counts; errors go to a mode-600 file on the host.
- **Installing:** dispatch `install-utils-pg-backup.yml`. It replaces scripts with temp-then-`mv`, so a running
  backup is never corrupted. It reports, but cannot fix, drift in the systemd units (those need `sudo`).
- **Tests:** the fixture tests (`scripts/tests/utils-pg-backup-test.sh`), plus the `utils-pg backup end-to-end`
  CI job. That job runs `ops/utils-pg/tests/e2e.sh` against a real `postgres:16` on GitHub's runners and proves
  a truncated dump is caught by both scripts.

## Daylight gate

Lights only dim when it is dark, if the owner turns it on. `PlexCommand.run` asks `DaylightGate.isDaylight()` as its
last check, only for a real `media.play` or `media.resume` (never a pause, the credits, a stop or a Debug recall);
a refusal is the outcome `IGNORED_DAYLIGHT` ("Ignored · daylight" on the dashboard).

- **Settings** (`DaylightSettings`, read like `LightingSettings`: the git-ignored `application.properties`, live
  reload on `PropertiesUpdatedEvent`): `daylight.enabled` (default off), `daylight.latitude` (-65 to 65) and
  `daylight.longitude` (required when on), `daylight.offset-minutes` (0 to 180, default 0: the room counts as dark
  that long before sunset and after sunrise) and `daylight.zone` (default `Europe/London`). Any invalid or missing
  value turns the gate off with one warning per distinct set of values (the setting and the problem, never the
  value); it never fails startup. What counts as valid is one class, `DaylightRules`, used by the gate's reader and
  by the dashboard's save, so the two cannot disagree.
- **Edit it on the dashboard** (Config, "Daylight"): `PUT /api/config/daylight` with
  `{"enabled": true, "latitude": "..", "longitude": "..", "offsetMinutes": "..", "zone": ".."}` (the values as text;
  numbers are accepted too). Same protection as every `PUT /api/config/**`: HTTP Basic, no CSRF token (stateless, no
  cookies). Off is saved even with no coordinates and needs no range checks; but on or off, a value that is not made
  only of the characters its setting needs (a decimal number, digits, a zone id of `A-Za-z0-9/_+-` up to 64 long: no
  backslash, `=`, `:`, `#`, `!`, space or line break, because `PropertiesRepository` writes values verbatim and a
  trailing backslash would join the next line on reload) is a `400`, as is, on, a missing or out-of-range value: `400` with `{"field": "daylight.latitude", "message": "daylight.latitude is
  required"}` (the setting and the problem, never the value) and nothing is written. A good save writes all five keys
  in one `saveProperties` call, so the live reload sees them together, then broadcasts the config. The generic
  `PUT /api/config/properties` still refuses these keys: its whitelist is the interval keys only, so the checks
  cannot be skipped. You can still edit the file by hand; the dashboard shows what the gate read.
- **What the dashboard shows** (the `daylight` block of `GET /api/config` and the `config` SSE event): the five saved
  values as text, `state` (`on` or `off`), `problem` (why it is off when a setting is wrong, from
  `DaylightSettings`, never the raw value) and, only while the gate is on and the sun can be worked out, `sun`:
  today's `sunrise`, `sunset`, `lightFrom` (sunrise + offset), `lightUntil` (sunset - offset) as `HH:mm` in the
  configured zone and `daylightNow`. It comes from `DaylightGate.report()`, the same code (and the same fail-open and
  once-a-day warning) as `isDaylight()`, with the injected `Clock`. `daylightNow` is as of the snapshot, not live.
- **Decision.** Light from sunrise + offset until sunset - offset, on the date in the configured zone (worked out from
  the injected `Clock`, never the container's zone), with the offset as elapsed time. Sunrise and sunset come
  through the `SunTimes` seam (`SolarSunTimes` wraps solar-utils' `SolarCalculator`, which is offline). If sunrise is
  not before sunset (polar day or night: the library gives midnight for both), or the calculation fails, the gate
  **fails open**: not daylight, so the lights act, with one warning a day.
- **Tweak points:** the events gated (`PlexCommand.dims()`), the fail-open choice (`DaylightGate`), the offset
  and the ±65° limit (`DaylightSettings`). A session-level decision (dim a whole film or none of it) is not built:
  a film started in daylight is not dimmed, a pause still recalls the stop scene, and a resume after dark dims.
- **The coordinates are not credentials.** They appear on the dashboard and in the settings mirror (the database
  copy of the settings file), as the old postcode did; the deploy is LAN-only and private. So the five `daylight.*`
  keys are deliberately not in `SensitiveKeys` (`SensitiveKeysTest` pins that), and `scripts/settings-export.sh`
  prints them like any other setting.
- **solar-utils comes from JitPack**, pinned to a commit (`com.github.gregochr:solar-utils:3625e28a0b`; the tag has
  moved once). The repository id is `jitpack`, never `github` (CI's `settings.xml` carries `GITHUB_TOKEN` for that
  id). `.mvn/maven.config` switches on the resolver's `groupId` filter and `.mvn/rrf/groupId-jitpack.txt` allows
  only `com.github.gregochr` from it, so every other artifact comes from Maven Central.
