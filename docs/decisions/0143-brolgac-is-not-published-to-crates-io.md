# 0143: `brolgac` is not published to crates.io

- Status: declined
- Date: 2026-12-15

## Decision

None of `brolgac`, `brolga-frontend` and `brolga-rt` is published to crates.io, and `cargo install brolgac` is not a way to install. This is a "use this instead" decline: install from the release archive or with `mise use github:brolgac/brolga`, both described in `INSTALL.md`.

The name `brolgac` is reserved. The owner published an empty library crate, version 0.0.0, on 2026-12-22, whose page says what the project is and how to install it. `brolga-frontend` and `brolga-rt` are not reserved, because both are internal.

## Why

Issue 224 asked for the decision. Every crate in the workspace has `publish = false`.

## Evidence

- `cargo install` builds a package's binary targets from source and installs the executables (the cargo book's page for `cargo install`, read 2026-12-15). The compiler needs two more things beside it, `lib/brolgac/libbrolga_rt.a` and `lib/brolgac/stdlib/`, which `scripts/dist.py` builds with a JDK 25 `javac` and the pinned Rust toolchain. An installed executable without them cannot build a program.
- The runtime refuses to compile without the workspace's cargo settings: `crates/brolga-rt/src/gc.rs` has a `compile_error!` unless frame pointers are forced, which `.cargo/config.toml` does. Not tested: what `cargo package` or `cargo install` does with that crate.
- `cargo yank` removes a version from the index only, and the crate "will still be available for download via the registry's download link" (the cargo book's page for `cargo yank`, read 2026-12-15). A published version cannot be withdrawn.
- The mise install was run on release 0.0.5 in Ubuntu 24.04 and 26.04 containers on 2026-12-15: it installs the whole archive, the compiler finds its libraries, and `Hello.java` builds and runs. mise's github backend reads the archive as it is, with no registry entry and no change to its name or layout.

## What is given up

- Nobody can depend on `brolga-frontend` as a library from crates.io. Its types are not a supported interface.
- `brolga-frontend` and `brolga-rt` stay unreserved, so someone else can publish under them.
- The placeholder has no code. The registry's policy allows removing a crate that only holds a name for long, unless its repository shows real development (read 2026-12-22).
- A Rust user's habit of `cargo install` does not work.

## What would reopen this

- A request to use the frontend or the class-file lifter as a library.
- An installer that fetches the runtime library and the class library on first run, so that `cargo install` could deliver a working compiler.
