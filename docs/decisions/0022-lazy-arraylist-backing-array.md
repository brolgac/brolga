# 0022: `ArrayList()` keeps allocating its backing array at construction

- Status: dropped after measurement
- Date: 2026-12-05

## Decision

`new ArrayList()` and `new ArrayDeque()` allocate their backing arrays in the constructor. They are not changed to allocate on the first `add`.

## Context

OpenJDK is known to delay `ArrayList`'s backing array until the first element. Ours allocates a 10-slot array at once. If many lists die empty, that array is wasted allocation and collector work. `HashMap`, `LinkedHashMap` and `HashSet` already delay their tables here, so only `ArrayList` and `ArrayDeque` were in question.

## Evidence

A build with temporary counters in the collection constructors and first-insert paths, run on every runnable corpus program and the ten benchmark programs.

- 117 of 283,503 `ArrayList` instances never received an element: 0.04%.
- Their arrays are 11.6 KB of 336 MB allocated.
- All 117 are in programs that allocate under 300 KB in total and never collect.
- The gateway, minimal-json and exp4j create no empty `ArrayList`, `ArrayDeque` or `HashMap` at all.
- 0.8% of maps stay empty, and their tables are already lazy.

## Consequences

- Given up: nothing measurable on these programs.
- The lazy form would add a branch to every `add` for no observed benefit.

## What would reopen it

A program in which a material share of lists stay empty, such as one that builds many objects with defensive empty-list fields, shown with the same counters (the patch is small: a counter in each constructor and at the first insert).
