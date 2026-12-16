# CLAUDE.md — CineLight (plex-webhooks)

CineLight turns Plex media-server webhook events into Philips Hue (and IKEA DIRIGERA) lighting changes: a movie
starts, the lights go down. Java 25, Spring Boot 4.1.2 (Framework 7, Jackson 3), Maven (`./mvnw`), React (Vite)
dashboard in `frontend/`, Spring Security 7 (stateless HTTP Basic), Server-Sent Events.

## ⚠️ Keep this file small

It is loaded into every session and subagent. Add a line here only for something a session must know *before it
opens any file*: a command, an invariant, a safety rule. Everything else goes in `docs/engineering/`:

| Topic | File |
|---|---|
| Builds, gates, CI workflows, what runs where | `docs/engineering/dev-and-testing.md` |
| How to write tests (read before touching any test) | `docs/engineering/test-standards.md` |
| The testing/CI reboot and its open phases | `docs/engineering/reboot-plan.md` |
| Deploy, release and Postgres phases | `docs/engineering/deploy-plan.md` |
| Roadmap (Apple TV) | `docs/engineering/roadmap.md` |
| The React UI redesign and its phases | `docs/engineering/react-ui-plan.md` |
| Code review rules and deliberate decisions | `AGENTS.md` |
| Review nits parked for the sweep | `docs/NITS.md` |

---

## ⚠️ How every code change is made (owner rule, 2026-11-07)

**Opus and Fable plan and review; Sonnet writes all the code.** A planning session never edits source, tests,
build files or workflows itself, not even a one-line fix. Docs (this file, `docs/`, `AGENTS.md`) may be written by
the planner.

1. **Plan, then review the plan adversarially**, with agents sized to the risk. A multi-phase change gets a plan
   doc under `docs/engineering/`.
2. **Delegate the build to a Sonnet subagent** (Agent tool, `model: "sonnet"`, its own worktree). The brief carries
   the plan, the files, the tests to write, the gates below and the `changelog.d/` entry. Sonnet runs the gates
   until green; the planner reviews the diff read-only and sends fixes back to Sonnet.
3. **Commit** on a feature branch (conventional commit, changelog entry).
4. **Push and open a ready PR** (not a draft) against `master`.
5. **Wait for CI and Codex, fix what they find** (through Sonnet), push again. Codex reviews a PR when it is opened
   and on an `@codex review` comment, **not** on later pushes: after a fix push, comment `@codex review`. 👀 means
   running (never merge on it), 👍 is a clean review, comments are findings.
6. **Merge (squash) only when all of these hold on the exact head commit:** CI is green; Codex has given 👍 on that
   head (an `@codex review` after the last push, answered 👍); no review thread is unresolved; and, once SonarCloud is
   wired in, it shows **zero open issues** on the PR, code smells included, even when its quality gate passes. Re-read
   all of them immediately before merging, and merge with `gh pr merge --squash --match-head-commit <sha>`. There is
   no branch protection on this repo yet, so this step *is* the gate.
7. **Multi-phase plans repeat 2–6 per phase**, each branched from the updated `master`.

Foundational changes (a new module, a concurrency core, shared infrastructure, a new gate) get at least two
independent review lenses before the PR opens, as well as Codex.

Never done by a session: creating or deleting tags, pushing to `master`, force-pushing a shared branch, running
`./release.sh` (the owner releases; see `docs/engineering/dev-and-testing.md` "Release and deploy").

---

## Engineering standards (shared with home-control; owner rule, 2026-12-15)

"Whatever standards we apply to home-control apply to CineLight and liminal: we are only as good as our weakest
link." The reference is home-control's `CLAUDE.md` ("Engineering standards") and `docs/DEVELOPMENT.md`.

- **Never lower a threshold, or add a suppression or exclusion (SpotBugs, Checkstyle, JaCoCo, OWASP, lint, Sonar),
  to make a build pass without asking the owner.** A fix beats a suppression; a suppression needs a written reason.
- **Get it right, not fast.** Every review finding about behaviour is fixed in its PR, including a speculative
  race, a torn read or an ordering edge. Tests prove their claims deterministically: a test that can pass by luck
  of the schedule is a should-fix. A PIT score at the threshold is not enough: kill the survivors that point at
  untested behaviour.
- **Nits are style only** and go to `docs/NITS.md`; nothing about behaviour is a nit (`AGENTS.md`).
- Gates, in the same places goldenhour and home-control have them: Checkstyle, SpotBugs + FindSecBugs, JaCoCo per
  class, changed-lines coverage, PIT, CodeQL, OWASP Dependency-Check, Dependabot, and lint for workflows,
  Dockerfiles and YAML. `docs/engineering/dev-and-testing.md` says which of these are live and which are still
  being added (the uplift is tracked there).

---

## The build ladder (gate on Maven's exit code, never on a grep of its output)

```bash
./mvnw compile -q                                            # seconds
./mvnw test -Dtest=SomeClassTest -q                          # one class
./mvnw checkstyle:check                                      # style only
./mvnw compile -q -Dfrontend.skip=true                       # skip the React build (npm ci + vite) in the Java loop
(cd frontend && npm test)                                    # frontend tests; `npm run lint` too
./mvnw clean verify --batch-mode --no-transfer-progress      # the CI gate
```

`clean verify` is exactly CI's `Build, Test & Coverage` job: Checkstyle (at `validate`), all unit and integration
tests, JaCoCo (**95% line and 90% branch for every class**, no exceptions; 95% line and 90% branch for the bundle), and
SpotBugs + FindSecBugs (High). PRs also need **90% of changed `src/main/java` lines** covered (`diff-cover`). Run
Maven in the foreground. Detail, plus PIT, the live-API tests and OWASP: `docs/engineering/dev-and-testing.md`.

- `application.properties` is git-ignored: copy `src/main/resources/application.properties.example`. The admin
  password comes from `CINELIGHT_ADMIN_PASSWORD`, which must be set (there is no fallback; the app will not start without it).
- Lighting goes through home-control's `hue-service` (`/v1` REST API, `hue.service-url`); there is no Hue library or
  bridge key here. `pacts/external/cinelight-hue-service.json` in home-control is generated by
  `HueServicePactTest` (`target/pacts/`): copy it there when the calls change.

---

## Cross-cutting invariants

- **Credentials never reach the browser.** `SensitiveKeys` defines what a credential is; the dashboard, the APIs
  and SSE carry only "set / not set". `GET /`, the SSE stream and the status APIs are public.
- **Hot-reload, no restarts.** Config changes go through `PropertiesRepository` and publish
  `PropertiesUpdatedEvent`; listeners update `volatile` fields. Only whitelisted keys are writable
  (`ConfigurationViewService`).
- **Graceful degradation.** A Hue, DIRIGERA or third-party failure logs and carries on; it never crashes the app or
  fails the Plex webhook.
- **Periodic work uses `ScheduledTaskManager`**; do not invent another scheduling pattern.
- **hue-service owns the bridge.** `gregochr.homecontrol.HomeControlHue` is the only code that talks to it (with
  `X-Client-Id: cinelight`); what the lights do per event is `gregochr.lights.PlaybackLights`.
- **No test makes a live network call.** Outbound HTTP is hue-service only, behind `HomeControlHue`.
- **The daylight gate is off by default and fails open.** It gates `media.play` and `media.resume` only (never a pause, the credits, a stop or a Debug recall); an invalid `daylight.*` value turns it off with a warning and never stops the app. Detail: `docs/engineering/dev-and-testing.md` ("Daylight gate"), `AGENTS.md`.

---

## Code standards and git

- Checkstyle (`.checkstyle/checkstyle.xml`, Google style with 4-space indent) and SpotBugs (High) fail the build.
  Suppress a SpotBugs finding only with a written justification (`spotbugs-exclude.xml`), and only after asking the
  owner.
- Conventional commits: `feat:`, `fix:`, `test:`, `build:`, `ci:`, `docs:`, `refactor:`, `chore:`.
- Every meaningful change adds its own `changelog.d/YYYYMMDD-<slug>.md` (see `changelog.d/README.md`).
- Never commit `application.properties` or any secret.
- When you change behaviour a `docs/engineering/` file describes, update that file in the same PR.
- **When mutating source to prove a test can fail, never restore with `git checkout --`, `git restore` or `git
  stash`**: they silently delete uncommitted work. Back up and restore with `cp`.
