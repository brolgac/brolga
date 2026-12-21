# 0110: An object's identity hash is a count kept in its header

- Status: adopted
- Date: 2026-12-12

## Decision

`Object.hashCode` and `System.identityHashCode` return a number stored in the object's 8-byte collector header. It is assigned the first time it is asked for and never changes. The numbers count 1, 2, 3 and so on in the order they are first asked for, stay within 31 bits, wrap to 1, and never use 0, which means "not yet assigned". The count starts at 1 in every process and after every `reset_runtime`.

The header becomes `{ state: u8, kind: u8, size: u16, hash: u32 }`. This amends decision 0019, which had given up room for a hash.

Two things follow from the same change:

- An unseeded `Math.random`, `Random` or `ThreadLocalRandom` takes its seed from the kernel's random source (`getrandom`), where it had mixed the clock with an identity hash.
- The allocator state that generated code writes is exported under a name that carries the header encoding's version (`JRT_GC_ALLOC_V2`). A compiler and a runtime archive that disagree about the header fail to link.

## Context

Issue 222: the identity hash was the object's address, shifted. A program could print it, which leaked the process's memory layout (and defeated address-space randomisation for a set-user-ID program), made output depend on the allocator, and stood in the way of any collector that moves objects.

## Evidence

Measured on the build host (i9-13900HX) with `tests/benchmarks/BenchIdentityHash.java`, pinned to core 8, 15 runs each, `d903fc4` against each tree, equal checksums. A workload is keys x rounds x passes over an `IdentityHashMap`-style use.

The count, as adopted:

| Workload | main | count | Result |
| --- | --- | --- | --- |
| 1,000 x 2,000 x 10 | 351.6 ms | 122.9 ms | 2.86x faster |
| 100,000 x 20 x 10 | 215.1 ms | 144.3 ms | 1.49x faster |
| 2,000,000 x 2 x 5 | 1.004 s | 0.472 s | 2.13x faster |
| 200,000 x 20 x 2, fresh keys | 268.2 ms | 209.4 ms | 1.28x faster |

A fixed-seed xorshift32 generator, tried first and dropped:

| Workload | main | xorshift | Result |
| --- | --- | --- | --- |
| 1,000 x 2,000 x 10 | 375.0 ms | 151.3 ms | 2.48x faster |
| 100,000 x 20 x 10 | 217.7 ms | 357.7 ms | 1.64x slower |
| 2,000,000 x 2 x 5 | 1.011 s | 1.551 s | 1.53x slower |
| 200,000 x 20 x 2, fresh keys | 275.6 ms | 473.4 ms | 1.72x slower |

The xorshift lost on large maps because keys allocated together landed in scattered buckets. The count keeps them in neighbouring buckets, as addresses did, and skips the shift.

- Memory: none. `size` went from `u32` to `u16` (a slab slot is at most 4096 bytes, a large object stores 0, and a compile-time assertion holds the largest class below the poison value) and the unused padding went.
- Compile time: within 0.2% of `main` on three budget programs, measured on the xorshift version.
- Two reviews, each with runs: every producer of a reference writes a header whose hash is zero, including both inline allocation forms, clones, interned strings and class mirrors, and both sweeps.
- Mismatched pairs, tried by hand with release builds: a new compiler with an old runtime, and the reverse, each fail with an undefined reference.

## What is given up

- **The values are predictable and show a count.** A hash tells a reader how many hashes were asked for before it. Input chosen to make identity-keyed objects collide is no harder than before, since addresses had predictable low bits.
- **The high bits are zero** until millions of objects have been hashed. A hand-written table that indexes on high bits would put every object in one bucket. The library's maps index on low bits.
- **A default `toString` prints `Node@1`.** The JVM's value is unspecified and differs between runs, so no program can depend on it; ours is now the same in every run (principle 1).
- **A failing `getrandom` ends the process** when a program asks for an unseeded generator. There is no fallback seed.
- **The version in the symbol name is bumped by hand** when the header encoding changes. No automated test builds an old runtime.

## What would reopen it

- A program whose secret depends on how many objects were hashed, or a collision attack on an identity-keyed table. A random start for the count per process is size S, at the cost of output that differs between runs.
- A measured workload where consecutive values cluster badly in a library map.
- Threads on more than one OS thread: the count is not atomic (decision 0090 keeps one carrier through 0.1).

## Amendment, 2026-12-12: the hash shares the header word with the lock (issue 197)

Stage 3 of cooperative threads (decision 0090) puts the monitor lock in the same 32-bit header word as the identity hash, so the header stays 8 bytes. The field is renamed `hash` → `word`.

- **The hash now has 30 bits**, 1 to 2^30 − 1, and wraps to 1 after 2^30 − 1. It is still assigned once and never changes, starts at 1 in every process and after every `reset_runtime`, and is never 0.
- **One encoding for every program.** An unhashed, unlocked word is 0; a hashed, unlocked word has bits 31 and 0 set with the hash in bits 1–30; a thin lock and an inflated lock use the other two states (table in `sched/monitor.rs`). Hashing a thin-locked object inflates it, and the monitor record keeps the hash until the lock deflates and writes it back.
- **The allocator symbol is now `JRT_GC_ALLOC_V3`.**
- **Evidence:** `BenchIdentityHash` against `main` at 2b8eb2b, equal checksums: 1.06x and 1.03x faster on workloads 1 and 2, equal on 3 and 4. A version that decoded the word fully on every read was 1.05 to 1.31x slower and was replaced by a one-test fast path. Tests hash a thin-locked object, lock a hashed one, deflate with a hash, and collect in between, plain and under stress.
- **Given up:** one bit of hash range (31 to 30 bits). No library map indexes on the high bits.
- **The count stays non-atomic** (issue 222): one OS thread runs every task, and assigning a hash never switches tasks.
