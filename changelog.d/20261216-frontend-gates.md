### Build — a per-file frontend coverage floor and frontend mutation testing

The dashboard's test coverage floor is now checked for every source file (99% of lines, 96% of branches) instead of across all of them together, and a weekly Stryker run mutates the dashboard code and fails below 83%. Four small tests were added for branches that nothing exercised. Nothing changes for someone using the dashboard.
