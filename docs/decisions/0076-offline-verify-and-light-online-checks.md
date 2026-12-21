# 0076: `just verify` runs offline; networked checks are a separate light target

- Status: adopted
- Date: 2026-12-08

## Decision

Checks are in two tiers. `just verify` is the heavy tier and passes with the network off once its caches are present. `just online-checks` is the light tier: it runs the checks that need the network (`cargo deny check` against the advisory database, and the checksums of pinned downloads), builds nothing heavy, and is not part of `just verify`.

`deny.toml` allows licences compatible with shipping under `MIT OR Apache-2.0` (decision 0071), crates.io as the only source, and reports duplicate crate versions as warnings. An exception is added only with a recorded reason. `cargo-deny` checks dev-dependencies too; it ran with `--exclude-dev` until the workspace's self dev-dependency was removed on 2026-12-09.

No hosted CI runs either tier yet. That is the owner's call, made when the repository is public.

## Evidence

- `just verify` passes with the network unshared (`bwrap --unshare-net`); one part that itself needs `bwrap` is skipped inside that wrapper. With the network on it passes in full.
- `just online-checks` takes about 15 s and exits 0.
- The first `cargo-deny` run found three `serde_json` advisories, a yanked `serde` release and a wildcard version on an internal path dependency. Upgrading through cargo and giving the path dependency a version cleared all of them. The compile budget moved by +0.2% to +0.7%.

## What is given up

- An advisory published after a merge is seen only when someone runs the light tier.
- Dev-dependencies are not checked by `cargo-deny` until its panic is fixed.

## What would reopen it

- Hosted CI being approved: the light tier is the first candidate, on the main branch only.

## Later changes

- 2026-12-09 (issue 95): the Miri and AddressSanitizer suites run on the dated nightly in `nightly-toolchain.toml`, and `just verify` exits at the start when it is not installed. The Unicode table check moved from `just online-checks` to a `just verify` part that reports SKIP when its files are not cached. The `jtreg` run reads its OpenJDK tag and commit from `tests/jtreg/pin.toml`; no jtreg release is pinned, because the script runs `javac` and `java` itself.
