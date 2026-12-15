### Security — CodeQL and a weekly OWASP Dependency-Check run in CI

`codeql.yml` scans the Java backend and the React frontend on every PR and weekly. `security-scan.yml` runs OWASP
Dependency-Check (fail at CVSS 7) weekly and on PRs that touch the pom or the frontend's package files, with the NVD
database cached; a scheduled run without `NVD_API_KEY` fails and opens an issue. Dependabot now also watches the
Dockerfile's base images.
