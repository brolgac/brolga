# 0008: Evaluating pure class initializers at compile time

- Status: dropped before building
- Date: 2026-12-05

## Decision

The compiler does not evaluate pure static initializers at build time into read-only data.

## Context

A class whose initializer is pure already runs before `main` with no guard. The idea was to go further and run such initializers in the compiler, to remove startup work and the remaining guards.

## Evidence

The ceiling was measured before any evaluator was written. A build that initializes every lazy class at startup and erases guards everywhere outside initializer-reachable code:

- cut guards on exp4j from 62 to 6, minimal-json 59 to 12, gateway 42 to 21, nbody 466 to 234;
- changed instructions by at most 0.3% on the nine programs, and wall time by −1.1% to +1.1%, in both directions;
- ran early-peak 15.9% slower, which is what lazy initialization buys.

The guards that remain are cold. No evaluator can beat that ceiling.

## Consequences

Class-initialization work goes into correctness (which facts allow a guard to be erased), not into removing more guards.

## What would reopen it

A program where guards or startup initializers are a measured share of run time, or a use for read-only data other than speed, such as smaller binaries.
