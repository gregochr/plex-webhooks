# AGENTS.md

CineLight: a single-module Spring Boot 4.2 / Java 25 app that turns Plex webhook events into Philips Hue (and IKEA
DIRIGERA) lighting changes. `CLAUDE.md` is the project guide; `docs/engineering/test-standards.md` holds the test
rules.

- Build gate: `./mvnw clean verify` runs the tests, JaCoCo, Checkstyle and SpotBugs + FindSecBugs (High). Gate on
  Maven's exit code. No test makes a live network call.
- Conventional commits (`feat:`, `fix:`, `test:`, `chore:`, `docs:`, `refactor:`), one `changelog.d/` entry per
  meaningful change. A PR merges only on the rules in `CLAUDE.md` (CI green, Codex 👍 on the exact head, no open
  threads, zero open SonarCloud issues once it is wired in). Never commit `src/main/resources/application.properties`; only `application.properties.example`.

## Code Review Rules

Report prioritised findings with `file:line` references: **P0** crash, data loss or security; **P1** correctness;
**P2** the rest. State what you did not examine. Checkstyle and SpotBugs gate style and common bug patterns in CI, so
do not spend findings on them.

Mark a finding that changes no behaviour anyone can see (naming, a weak test name, a log line, a stale comment) as a
**nit** (P2). Nits are recorded in `docs/NITS.md` and fixed in a sweep, so they do not block a merge. **Nothing about
behaviour is a nit:** a race, a torn read, an ordering edge, a test that can pass by luck of the schedule, a
surviving PIT mutant that points at untested behaviour, anything that can lose state, leak a credential or an
identifier, or flake a build. Those are P0/P1 (or at least should-fix) and are fixed in the PR that raised them.
Never suggest lowering a threshold or adding a suppression or exclusion to get a build through; that is the owner's
call.

Focus on:
- **Thread safety.** Webhook requests, the SSE scheduler and `@EventListener` config reloads run on different
  threads. Shared mutable state must be `volatile` or otherwise safely published (see "Deliberate decisions").
- **Hot-reload correctness.** Config changes arrive as `PropertiesUpdatedEvent`; a component that caches a property
  and does not listen for the event serves stale config until restart.
- **Graceful degradation.** A Hue bridge, DIRIGERA hub or third-party API failure must log and carry on, never
  crash the app or fail the Plex webhook response.
- **Config write safety.** Only whitelisted keys (`ConfigurationViewService`) may be written through the config
  API; anything that widens what can be written, or writes outside `PropertiesRepository`, is a defect.
- **Security.** `SecurityConfig` is stateless HTTP Basic with CSRF off. Reads (`GET /` (the React dashboard), SSE, Hue,
  DIRIGERA and config views) and the Plex webhook (`POST /plex`) are public; only `PUT /api/config/**` and
  `POST /api/debug/**` require authentication, and every other request falls through to `anyRequest().permitAll()`.
  So any new state-changing route is public unless it is added to an `authenticated()` matcher: flag that, and any
  secret logged, returned in a response or rendered into a page. The public config surfaces (`GET /api/config/sections`,
  `GET /api/config`, the SSE `config` event) must never carry a credential value (`hue.application-key`,
  passwords, tokens), masked or not.
- **Deploy safety.** Nothing may bake `application.properties` or `.env` into the image (`.dockerignore`, and the
  CI image test). Settings are read and written only at `cinelight.config-file` when it is set. Only
  `/actuator/health/**` is reachable, and the `container` health group includes no third party. **A
  `runs-on: self-hosted` job must never trigger on `pull_request`, `pull_request_target` or `issue_comment`**:
  this repo is public, and the runner is the production host.
- **Backup scripts (`ops/utils-pg/`) fail closed and leak nothing.** This repo's workflow logs are public, so
  no table name, row, `set -x` output or dump artifact may reach them. A missing database, a partial dump or a
  low restored row count must fail, never warn. Scripts are installed with temp-then-`mv`, never `cp` over a
  file that may be running.
- **The playback database never touches the lights (D2).** `PlaybackService.process` only offers to
  `PlaybackHistoryWriter`'s bounded queue; any code that makes the webhook wait on JDBC, lets a database exception
  reach `process`, or makes startup depend on the database is a defect. Event ids come from
  `max(nextId, millis*1000)` inside the lock and are raised past the stored `max(id)` before the writer is marked
  ready. The `database` health group stays out of `container`, and nothing may gate on aggregate `/actuator/health`.
- **The settings copy is one-way and credential-free (D3).** The file is the only source; nothing may read
  settings back from the database. `SettingsDiff` must exclude every `SensitiveKeys` key and all
  `spring.datasource.*` keys, and anything that could put a credential value into `setting` or `setting_change`
  is a defect. `ConfigurationViewService.saveProperties` stays `synchronized`, and a CR or LF in a key or value
  is refused.
- **Tests that cannot fail.** `any()` where the value is knowable, `lenient()`, `Thread.sleep`, a fixed `Clock` on
  a date that could be today, a live network call in a test.
- **Tests must be deterministic.** A wait that can pass by luck of the schedule, a timing assumption, shared static
  state or an order dependency is a should-fix, not a nit. A new test must fail without the behaviour it claims.
- **Thresholds and suppressions.** A diff that lowers a JaCoCo, PIT, coverage or lint threshold, or adds a
  SpotBugs, Checkstyle, OWASP or lint suppression or exclusion, needs the owner's recorded say-so in the PR.
- **Changelog.** Every meaningful change adds a `changelog.d/YYYYMMDD-<slug>.md` entry.

### Deliberate decisions: do NOT report these as bugs without new evidence

- **Playback events run on one FIFO queue (`EventQueue`, 64 deep), not on the webhook's thread.** `POST /plex` answers
  at once; a single worker applies the events in arrival order, so a pause and a resume can never reach hue-service the
  wrong way round (`synchronized` alone gives no order). When the queue is full the event is recorded as `FAILED` with a
  warning that carries no personal data. `PlaybackLights` keeps its lock only for thread-safety. A lighting failure is
  an outcome, never an exception.
- **The session lives in memory.** A restart of CineLight during the credits loses the restored marker (the fade
  itself keeps running in hue-service); a later pause or stop of that film recalls a scene as it would mid-film. A
  `media.stop` of the session's own item ends it even when its rule is off or the playback skips the lights (another
  item's stop, a track on another player, leaves it alone). The session expires on its own end time (the credits event's
  time plus what was left of the film, plus a 5 s margin): a `media.play` of the item after that starts a new session,
  so a lost or dropped stop cannot make a rewatch undimmed, and a pause or a no-snapshot credits during the fade does
  not make a play look like a rewatch.
- **Nothing personal is logged.** `POST /plex` logs the event, media type and ratingKey; never the payload, titles,
  account, player or addresses, at any level. The same holds for the SSE clients (no address or browser) and the
  DIRIGERA hub (no address).
- **The Debug endpoint only recalls scenes.** Its synthetic events have no item, so they stay outside the playback
  session.
- **hue-service is the only path to the bridge.** CineLight keeps no bridge address, id or key; the Hue TLS decisions
  are home-control's.
- **`volatile` fields instead of `synchronized`** for hot-reloaded config (`ConfigService`, `LightingSettings`,
  `DaylightSettings`). Writes are whole-value replacements from one event thread; readers need visibility, not
  atomic compound updates.
- **The daylight gate (`gregochr.lights.DaylightGate`) is per event, off by default, and fails open.** It gates only
  `media.play` and `media.resume`, the two events that dim, and never a Debug recall. A pause, the credits and a stop
  are never gated, so a room dimmed in the dark is always brought back, even if the credits land after sunrise. The
  consequence is known and is a tweak point, not a bug: a film started in daylight is not dimmed, pausing it recalls
  the stop scene as it always has, and a resume after dark dims it (no snapshot was taken, so the credits recall the
  stop scene). Invalid or missing `daylight.*` values turn the gate off with one warning per distinct value and never
  fail startup. If the sun's times cannot be told (polar day or night, or a failure), the gate fails open: the lights
  act, with one warning a day. The coordinates are not credentials: they show on the dashboard and are copied to the
  settings mirror, like the postcode before them (LAN-only, private deploy), so `SensitiveKeys` deliberately does not
  list them. solar-utils comes from JitPack only (the repository id is `jitpack`, scoped to `com.github.gregochr`
  by the resolver's groupId filter in `.mvn/`), pinned to a commit.
- **The daylight settings are edited through their own endpoint, `PUT /api/config/daylight`, never through
  `PUT /api/config/properties`.** One class, `DaylightRules`, says what is valid and is used by both the gate's reader
  and the save, so they cannot disagree; the generic endpoint's whitelist stays the interval keys so it cannot skip
  those checks. Every value must be made only of the characters its setting needs, on or off (a decimal number, digits, a zone id of `A-Za-z0-9/_+-` up to 64 long; `PropertiesRepository` writes values verbatim and does not escape a backslash, so a trailing one would join the next line on reload), otherwise `400` naming the field, never the value. Off needs no more than that (blank is fine, no range checks); on also needs values in range,
  and all five keys go in one `saveProperties` so the live reload sees them together. It has the same protection as
  the other config writes (HTTP Basic, no CSRF token, stateless). The dashboard's sun times come from
  `DaylightGate.report()`, the same code and fail-open as the gate, not a second calculation. The keys stay out of
  `SensitiveKeys` (coordinates are accepted on the LAN dashboard and in the settings mirror).
- **Config carries a server revision; clients apply only newer.** Every configuration the server hands out
  (`GET /api/config`, a save's answer, each `config` SSE event) carries `revision: {bootId, seq}`, taken in
  `ConfigController` under the lock that also covers the change and the queuing of its event (events are then sent
  in that order by one dispatcher in `SseService`). The dashboard's reducer applies a configuration only if its
  `bootId` differs (the server restarted) or its `seq` is greater, whichever channel it came by. Client-side counting
  cannot order two channels, so do not reintroduce it. A daylight refresh replaces only the daylight block and keeps
  its own revision, so a whole config it overtook still brings the rest. `pendingWrite` (the optimistic-write
  rollback token) is separate: it is about optimistic writes, not ordering.
- **Public read endpoints** (dashboard, SSE, Hue/DIRIGERA status, config views): the app runs on a home LAN and
  the dashboard is meant to be viewable without signing in. Writes are what is protected.
- **Jackson 3 (`tools.jackson`) in the app's own code; Jackson 2 only as annotations.** Checkstyle bans
  `com.fasterxml.jackson.databind`/`.core` imports (the shared `com.fasterxml.jackson.annotation` is fine).
  Jackson 3 silently ignores Jackson 2's `@JsonDeserialize`, so a Jackson 2 import is a defect, not a style nit.
- **Playback events are dropped, not queued, while the database is not ready (D2).** The in-memory ring still has
  them; history matters less than the lights, so there is no backlog replay. Likewise a full writer queue drops.
- **Aggregate `/actuator/health` goes DOWN when the database is down.** Nothing reads it; Docker and the scripts
  read `/actuator/health/container`.
- **Admin password default `changeme`** via `${CINELIGHT_ADMIN_PASSWORD:changeme}`: a development fallback only.
