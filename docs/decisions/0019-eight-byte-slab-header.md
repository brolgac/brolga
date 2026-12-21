# 0019: An 8-byte object header

- Status: adopted
- Date: 2026-12-05

## Decision

The collector's per-object header is 8 bytes, `{ state: u8, kind: u8, _pad: u16, size: u32 }`, in place of 24. (Decision 0110 changed the fields to `{ state: u8, kind: u8, size: u16, hash: u32 }`, still 8 bytes.) A free slot's list link sits at payload+8. A large object carries a 16-byte prefix (`next`, `size`) in front of its header. The `size_class` field is removed.

## Context

The mark-region prototype (0011) showed that slab collects more often than it needs to because the header was 24 bytes, between 30 and 46% of counted bytes on the measured programs. Bump allocation (0015) failed because it lengthened the inline allocation sequence; a smaller header shortens it.

## Evidence

One quiet session on the reference build machine, `main` at `c1cca1d` against the branch, 30 runs after 3 warm-ups pinned to one core in the corpus container, callgrind with its cache simulator. Outputs match the JVM on every program.

| Program | Wall time | Collections | L1 misses | Peak RSS |
| --- | ---: | ---: | ---: | ---: |
| havlak | −15.2% | 56 → 55 | −25% | −22% |
| exp4j | −4.9% | 139 → 98 | −27% | +4% |
| fannkuchredux | −4.0% | none | — | 0% |
| gateway | −2.2% | 198 → 135 | −27% | 0% |
| minimal-json | +0.9% | 150 → 120 | −20% | 0% |
| early-peak | +0.1% | 26 → 20 | −30% | −12% |
| storage | +13.9% | 199 → 199 | −3% | −5% |

- Compile budget: −0.9 to −1.1% on all four programs.
- Inline sequence, from `objdump` of a fixture: object 42 → 37 instructions, constant array 46 → 43, run-time array 60 → 59. The header is one 8-byte store where it was three.
- Removing `size_class` alone is neutral in time and saves 1 to 2% of instructions where allocation is hot.
- Storage's loss is threshold phase. Its live set is under half of the 1 MiB threshold floor, so both builds collect 199 times, but the new layout's collections land with 340 KB live against 165 KB. With the floor at 1.25 or 1.5 MiB in both builds the new layout collects less often and with less live data. That experiment used temporary counters on an older base.
- An outside adversarial review of the layout found it sound and found one accounting slip, fixed before merge: the heap-limit checks for a large object now count its prefix.

## Consequences

- Every size class must hold a free slot's header, poisoned class word and link: 24 bytes. A compile-time assertion covers every class.
- Allocation paths, in the runtime and in generated code, read a slot's link before zeroing its payload.
- Only `large_prefix`, which asserts the kind, steps in front of a header.
- Generated code builds the header with the runtime's `slab_header_word`. The run-time-size path relies on `slab_header_word(0) == 0` and on 64-bit pointers; both are asserted. The encoding is little-endian only, and a big-endian build fails to compile.
- A test replays every inline allocation through the runtime and compares the slot bytes. A test requires a stale reference to fault on dispatch in stress mode, which is why the link is not at payload+0.
- Given up: a 16-byte smallest class; room in the header for a lock word or a forwarding pointer (a hash was fitted in later, decision 0110); Storage's speed at the current threshold floor.

## What would reopen it

- A common object size below 24 bytes in total.
- A big-endian or 32-bit target.
- A collector or language feature that needs per-object metadata beyond 8 bytes, such as a moving collector's forwarding pointer.
- Evidence that threshold-phase losses like Storage's occur in real programs. That reopens the threshold policy (a fixed floor against a periodic workload), not this layout.

## Amendment, 2026-12-12

The last field is now `word: u32`, the object's lock and identity hash (decision 0110's amendment), still in an 8-byte header: `{ state: u8, kind: u8, size: u16, word: u32 }`. "Room in the header for a lock word" in what was given up is now taken, by sharing the hash's 32 bits. A forwarding pointer still has no room.
