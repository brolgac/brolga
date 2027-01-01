# 0002: No OpenJDK source in the repository or in front of library authors

- Status: adopted
- Date: 2026-12-03
- Changed by: 0287

## Decision

OpenJDK source is not copied into this repository, and nobody opens it while writing standard library code. Library code does not reproduce OpenJDK's implementation, meaning its code, internal structure or control flow, whether read or recalled from memory. A generic name that matches one inside the JDK is not a violation (owner's ruling, 2026-12-05: the implementation is what must not be taken; names of private methods are not).

One exception exists since 2027-01-01. A judge that never writes or reviews code may see the source to settle whether a disputed method of ours takes over OpenJDK's implementation (0287).

## Context

OpenJDK's library is GPLv2 with the Classpath exception; its tests are GPLv2 without the exception. This project's own code is meant to be released under a permissive licence. Copying, or writing code derived from reading, would put that at risk.

## Evidence

Reasoning about licences, not measurement. The specification used in its place is public and sufficient in practice: the JDK API documentation, the JLS and JVMS, and what a probe program prints on the real JVM. Every behaviour fixed so far was settled by a probe.

## Consequences

- Behaviour is learned by running the JVM, which is slower than reading its source and sometimes takes many probes (the `copyOf` identity rule took 46 cases).
- Third-party tests are fetched at a pinned commit and run in place; see 0014.
- `AGENTS.md`, "Third-party code", carries the rule for every agent.

## What would reopen it

The owner's decision, and only that.
