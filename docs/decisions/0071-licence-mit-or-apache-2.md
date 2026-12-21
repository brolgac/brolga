# 0071: The project's own code is licensed `MIT OR Apache-2.0`

- Status: adopted
- Date: 2026-12-08

## Decision

Everything written for this project is offered under the MIT licence or the Apache License 2.0, at the user's choice. The owner decided this on 2026-12-08; it settles the top-level `LICENSE-MIT` and `LICENSE-APACHE` files and the workspace's `license = "MIT OR Apache-2.0"`, which had been provisional.

The choice covers the compiler, the runtime, `jstdlib/`, the scripts, the tests and the documents. It does not change the terms of code and data that came from elsewhere:

- `classlib/` is TeaVM's code under Apache-2.0, and `java.time` there is ThreeTen-Backport's under BSD-3-Clause and Apache-2.0 (decision 0051). Those files keep their terms, with `classlib/LICENSE` and `classlib/NOTICE`.
- Generated data tables keep the terms of their sources: the Unicode Character Database, CLDR and the IANA time zone database.
- Rust dependencies keep theirs.

## Evidence

Reasoning, not measurement.

- The owner's aim, stated 2026-12-07, is a licence that is friendly to open-source use and chosen deliberately.
- The dual form is what the Rust ecosystem uses, which this compiler is built in and built on. Apache-2.0 carries an explicit patent grant; MIT is compatible with GPLv2 projects, which Apache-2.0 alone is not.
- The class library already rests on Apache-2.0 code, so no stricter licence was available without replacing it.

## Consequences

- **A compiled program is not MIT-only.** The runtime and the library classes a program uses are linked into its binary. The parts from `classlib/` stay Apache-2.0 or BSD, so a distributed binary carries those notices whichever licence the user picks for the project's own code. The release archive ships them in `share/doc/brolgac`.
- A new import or data source must be compatible with both licences on offer. GPL-licensed code, OpenJDK's included, stays out (decision 0002).
- Still open, for the release checklist: the wording of the copyright line (now "the brolgac authors"), the terms under which outside contributions are accepted, and the review of every dependency's and data source's licence in `THIRD-PARTY` (issue 22). Each recorded licence call is revisited there.

## What would reopen it

- A dependency or data source found to be incompatible with either licence.
- The owner choosing to take outside contributions under different terms.
