# 0004: A hand-written regex engine, with a time box on parity

- Status: adopted
- Date: 2026-12-02

## Decision

`java.util.regex` is a Java engine written for this project in `jstdlib/java/util/regex`: a parser to a tree, a compiler to flat `int[]` code, and an iterative backtracking machine. Work on exact parity with OpenJDK stopped at a fixed allowance; further regex work happens only when the owner asks.

## Context

Two engines were tried and removed first.

- The Rust `regex` crate behind runtime functions. It is not a backtracking engine and has no backreferences or lookaround, so it could not match `java.util.regex`.
- TeaVM's engine: wrong captures under quantifiers, missing constructs, empty error descriptions.

Regex then began to dominate a phase, which is the case design principle 9 exists for.

## Evidence

`tests/regex-battery/` holds 53,835 generated cases and a driver that prints everything observable about each. `regex_battery_matches_openjdk` runs it on the JVM and natively inside `just check` and must show zero differences on the supported surface.

## Consequences

- No Rust dependency and no runtime ABI for regex.
- Unfinished at the time box: `CANON_EQ`, `\X`, memoization against catastrophic backtracking, and further battery seeds.

## What would reopen it

A real program that needs one of the unfinished items, or the owner asking.
