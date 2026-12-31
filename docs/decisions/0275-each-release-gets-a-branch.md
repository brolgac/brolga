# 0275: Each release gets a branch of its own

- Status: adopted
- Date: 2026-12-30

## Decision

When everything that belongs to a release is merged, it gets a branch such as `release-0.3`. The last tests run there, and the tag goes on that branch. `main` takes changes for the next version from then on. A fix for the release goes into `main` first and is then copied to the branch. The owner decided this on 2026-12-30.

## Evidence

Until 0.3, `main` was closed while a release was tested. On 2026-12-30 a finished change from a contributor (#1176) and one of our own (#1123) waited for that reason, and the tests of 0.3's archive were still ahead.

## Given up

- A late fix needs its tests twice, on `main` and on the release branch.
- The checks on GitHub don't run on the release branch. So a fix goes through `main` first, and the owner approves each change to the branch.
- Until the tag, `main` has changes that the coming release doesn't have.

## Not chosen

A branch for the next version, with `main` kept for the release. The checks on GitHub, among them the comparison with OpenJDK, run only for pull requests to `main`. Changes on the other branch would miss them and would have to be merged a second time.

## Reopen when

Copying fixes goes wrong, for example when a release is missing a fix that `main` has, or when late fixes are so many that the second round of tests costs more than the waiting did.
