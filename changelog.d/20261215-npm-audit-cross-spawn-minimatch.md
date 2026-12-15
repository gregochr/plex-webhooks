### Build — Frontend dependency audit passes again

The frontend lockfile moves `cross-spawn` to 7.1.2 and the `minimatch` overrides for `eslint` and `@eslint/config-array` to 11.0.13, which clear the new critical and high advisories that were failing the `npm audit --audit-level=high` step. Only `package.json` and `package-lock.json` change; the audit level is unchanged.
