# 0012: Prefetch on the slab free-list pop

- Status: dropped after measurement
- Date: 2026-12-05

## Decision

The allocator does not prefetch the next free slot.

## Context

Popping a free slot reads a pointer stored in memory that is usually out of the cache. A prefetch of the following slot is a standard remedy. Cranelift 0.138.1 has no prefetch instruction and no inline assembly, so only the runtime's own pop (`alloc_raw`) could carry one; allocation from compiled code could not.

## Evidence

Branch `slab-prefetch` from `4b7eea4`, a T0 prefetch in `alloc_raw`:

- gateway's median went from 64.8 to 64.4 ms (−0.7%, inside its session spread), with instructions +0.18%;
- Storage and early-peak moved with identical instruction counts, and both allocate from compiled code the change does not touch, so that is code placement.

callgrind's cache simulator does not model prefetch, so its miss counts cannot show the effect either way.

Emulating a prefetch in compiled code with a guarded real load was declined without building: it adds a branch and a load to every inline allocation, and a real load can stall where a hint cannot.

## Consequences

The misses at the compiled-code pop (0.84 M on Storage, 0.73 M on early-peak) are addressed by bump allocation in fresh slabs, which writes and never reads a cold slot.

## What would reopen it

A prefetch instruction in Cranelift, and the free-list pop still showing in miss counts after bump allocation lands. Measuring it needs hardware counters.
