# 0025: Lazy sweep

- Status: dropped after measurement
- Date: 2026-12-06

## Decision

The collector keeps sweeping every slab at each collection. Sweeping a slab only when its size class runs out of free slots is not adopted. The work is kept, unmerged, as `b2b4b15` on branch `lazy-sweep`.

## Context

Records 0011 and 0012 put slab's cost in cache traffic: the sweep reads every slot header, and the later free-list pop reads the slot again after it has left the cache. Sweeping one slab at a time, just before allocating from it, should let the pop hit what the sweep just read. The keep rule, fixed before building, was that misses fall and no program slows.

## Evidence

Branch from `ab8226c` against `main`, `compare_builds.py` on the reference build machine in two sessions (30 runs after 3 warm-ups, callgrind with its cache simulator), plus `perf` and `hyperfine` on the host for the two first-party programs.

- minimal-json is 1.7% slower and exp4j 2.0% slower in both sessions, with instructions flat.
- Simulated L1 read misses move between −2.6% and +2.4% on every program except early-peak, where they fall 21%. The gateway's real L1 load misses rise 7%.
- early-peak runs 5.5% faster on the host, with real L1 misses down 17% and misses in compiled code down 67%.
- Collections are identical: the same `collect_locked` count on all ten programs, and every output matches.

The idea works only where allocation follows the sweep closely. The likely reason it fails elsewhere is that a 64 KiB slab is larger than the 48 KiB L1 cache, so sweeping a whole slab evicts its first slots before allocation reaches them. That explanation was not measured directly.

The full verify did not run on this branch.

## Consequences

- Given up: about 5% on programs like early-peak that allocate straight through freshly swept slabs, and the skipped sweep of slabs a program never returns to.
- Two findings stand for later work. Counting live bytes during marking matches the sweep's count exactly, checked at every stress collection of the workload test. The sweep and the next mark can be decoupled without changing when collections happen.

## What would reopen it

- Sweeping in pieces smaller than L1, 4 to 8 KiB of a slab at a time.
- Bump allocation (0015) landing, since a per-slab sweep is where wholly free slabs would be found.
- A way to count the third-party programs' cache misses on real hardware, to find the cause of the minimal-json and exp4j slowdowns.
