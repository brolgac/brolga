# 0006: Our own collector, not MMTk

- Status: declined (MMTk)
- Date: 2026-12-05

## Decision

The runtime keeps its own collector in `crates/brolga-rt`. MMTk is not adopted.

## Context

MMTk offers several production collectors behind one interface, including Immix. The alternative considered was to improve our own slab mark-sweep collector.

## Evidence

Reasoning from MMTk's documented design, not a measurement. Its fixed costs fall on what this project sells: startup time, memory and binary size of small programs.

- A collector thread, where the runtime today has none and runs one Java thread.
- A large dependency tree linked into every program.
- Stress mode (a collection on every allocation, with swept-slot poisoning), the sanitizer runs and the Miri runs would each have to be rebuilt around it.

## Consequences

Collector improvements are our own work; see 0011 to 0013.

## What would reopen it

Real threads. When the runtime runs more than one Java thread, a spike measuring hello's startup and peak memory under MMTk is the agreed first step.
