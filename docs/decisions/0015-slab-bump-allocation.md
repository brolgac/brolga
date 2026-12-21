# 0015: Bump allocation in fresh slabs

- Status: dropped after measurement
- Date: 2026-12-05

## Decision

The slab allocator does not bump-allocate in fresh, wholly free or pooled slabs. Every allocation still pops a free list. The work is kept, unmerged, on branch `slab-bump`.

## Context

The mark-region prototype (0011) showed that slab's cost is cache traffic: the free-list pop reads a pointer out of a cold slot, and the sweep reads every slot header. Bump allocation was the idea aimed at the first of those without changing the heap layout. Each size class got a bump range, tried before the free-list pop in the runtime and in generated code; the sweep stopped at each active slab's cursor and pooled slabs left empty.

## Evidence

One session on the build host (i9-13900HX), `main` at `1d7c8cd` against the branch, 30 runs after 3 warm-ups pinned to one core in the corpus container, callgrind with its cache simulator, outputs identical to `main` and the JVM.

| Program | Time | L1 read misses | Peak RSS |
| --- | --- | --- | --- |
| gateway | 64.2 → 70.1 ms (+9.2%) | 4.27 → 3.29 M | 5.5 → 5.1 MB |
| Storage | 44.9 → 46.7 (+4.0%) | 4.56 → 3.57 M | 4.5 → 4.3 |
| minimal-json | 93.7 → 96.9 (+3.5%) | 5.72 → 4.51 M | 4.7 → 4.5 |
| Havlak | 97.5 → 97.9 (+0.4%) | 25.03 → 23.44 M | 16.0 → 15.5 |
| exp4j | 60.6 → 57.7 (−4.8%) | 3.11 → 2.44 M | 5.2 → 5.0 |
| early-peak | 22.7 → 17.3 (−23.9%) | 4.92 → 2.73 M | 18.0 → 12.0 |

- The memory side worked: read misses fell 6 to 45% on every program that collects, and resident memory fell everywhere.
- The compile budget failed: instructions rose 3.8 to 4.7% against `main`, and gateway 6.3% against the recorded entry.
- Gateway's slowdown, from `perf` top-down counters: of 125 M extra pipeline slots, 115 M are front-end bound, while memory and store stalls fall. Every allocation site carries a bump and a pop, which costs code size and registers in hot string code, and compile time at every site.
- Marking the pop blocks cold recovered 5.6 M of 20.7 M extra cycles and was reverted.

Three properties were tested and mutation-checked on the branch: stress mode routes every allocation through the runtime; an inline allocation leaves the heap as the runtime's path does, shown by replaying every allocation both ways; a pooled slab reused for another size class leaves no stale header.

## Consequences

- Given up: early-peak's 24%, exp4j's 5%, lower resident memory, and a warm allocation path on young heaps.
- The replay test does not depend on bump allocation and moves to `main` with the next allocation change.
- The next slab change is a smaller object header. The header is 24 bytes, between 30 and 46% of counted bytes on the measured programs, and an 8-byte header shortens the inline sequence where bump allocation lengthened it.

## What would reopen it

An inline sequence no longer than today's. One route is a bump-only inline path, with the collection threshold folded into the bump limit and the sweep handing free runs to the runtime as bump ranges; that moves free-list allocation into the runtime and needs Havlak's fragmented heap measured first. The smaller header may also change which side of the trade wins, so this is measured again after it.
