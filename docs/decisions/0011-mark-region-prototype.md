# 0011: Mark-region allocation

- Status: dropped after measurement
- Date: 2026-12-05

## Decision

The mark-region heap (32 KiB blocks, lines, bump allocation into holes) is not adopted. The slab collector stays. The prototype is kept, unmerged, as commit `385af4c` on branch `mark-region-prototype`.

## Context

The prototype was built in four parts against a keep-or-drop bar fixed before measuring, with one retry at 128 B lines allowed and thresholds that did not move.

## Evidence

One session, 30 runs, all outputs matching the JVM. Time and memory against slab:

| Program | 256 B lines | 128 B lines |
| --- | --- | --- |
| Havlak | +22.5%, 16.02 → 20.00 MB | +25.8%, 19.23 MB |
| minimal-json | −4.4%, 4.70 → 5.77 MB | −5.9%, 5.75 MB |
| Storage | −17.3% | −9.6% |
| gateway | −14.7% | −14.8% |
| exp4j | −6.0% | −7.9% |
| early-peak | −45% | −46% |

Havlak failed on time and memory and minimal-json on memory, at both line sizes.

Diagnosis:

- Havlak's collections are equal in number (56), but each costs 10.8 M instructions against 6.6 M, from exact line marking. Holes of about 1 KiB send 239,775 allocations to the runtime against 1,374, at about 920 instructions each.
- The memory is not the heap, which peaks smaller than slab's (10.22 MiB against 11.56). glibc's `memalign` leaves about 40 KiB beside each aligned 32 KiB block; a C program reproduces it.
- The wins are cache traffic, not instructions. L1 read misses fall from about 4.7 M to 0.2–1.1 M. Between 74 and 85% of slab's misses are its sweep reading every slot header.
- Slab collects more often because it counts a 24-byte header per object where the prototype counted 8.

## Consequences

- The sweep-loop improvement found on the way was merged on its own (`d1dc09e`).
- The cache findings became slab work that keeps the heap layout: see 0012, 0013 and the roadmap.

## What would reopen it

A second attempt needs blocks taken from large aligned chunks, and a path for small holes costing tens of instructions. Its author expects it to match slab on Havlak, not beat it; a win there needs objects to move, which is a far larger change. It would start with its own bar.
