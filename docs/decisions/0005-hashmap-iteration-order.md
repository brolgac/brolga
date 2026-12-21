# 0005: `HashMap` iterates in OpenJDK's order

- Status: adopted
- Date: 2026-12-03

## Decision

`HashMap`, and `HashSet` on top of it, iterate in the order OpenJDK's do: power-of-two buckets, the hash spread `h ^ (h >>> 16)`, load factor 0.75, bucket order and then chain order.

## Context

The API leaves iteration order unspecified, so any order is legal. But the JVM is this project's oracle (principle 7), and real programs print maps. An earlier `HashMap` iterated in insertion order, and every fixture that printed a map by iteration differed from the JVM.

## Evidence

The differential tests and the corpus compare stdout with the JVM's. Programs that print a `HashMap` match only with the same order. The rule was learned from the API documentation and probes, not from OpenJDK's source (0002).

## Consequences

- An implementation is free to change anything that keeps bucket and chain order: entry storage, small-map forms, scalar replacement of iterators.
- It is not free to use an open-addressing or insertion-ordered layout, which would be faster.
- Open gap: buckets with eight or more colliding keys. OpenJDK turns those into trees, which can change order; ours stay chains.

## What would reopen it

Nothing short of giving up byte-identical output with the JVM as the test oracle.
