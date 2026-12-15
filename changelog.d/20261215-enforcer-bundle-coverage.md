### Build — Enforcer rules, and the bundle coverage floor is now 95% lines / 90% branches

maven-enforcer requires Java 25+, Maven 3.9+, converged dependency versions (`requireUpperBoundDeps`) and no duplicate
versions in the pom, as in home-control. The JaCoCo whole-project backstop rises from 80% lines to 95% lines and 90%
branches; the per-class rule is unchanged.
