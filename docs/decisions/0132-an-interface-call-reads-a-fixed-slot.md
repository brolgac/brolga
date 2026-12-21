# 0132: An interface call reads a fixed slot of the receiver's interface table

- Status: adopted
- Date: 2026-12-14

## Decision

- Every interface that an emitted interface table holds gets a slot number, chosen so that no table holds two interfaces at one number. Each class's table holds each of its interfaces at that interface's number, with holes between. A hole has the id `ITABLE_HOLE`, which no interface has, and null methods. `itable_len` is the table's physical length, holes included.
- An interface call tests the receiver for null, tests `itable_len > slot`, loads the entry at the slot, compares its interface id with the called interface's, and loads the method. A failed test takes the call to `jrt_itable_lookup`, which scans the table and throws what the JVM throws.
- The compare is the check. Nothing is proved and no build setting changes the sequence, so the unoptimized build, the optimized build, the build with proofs trusted and the JIT run emit the same code.
- Every reader of an interface table treats `itable_len` as a physical length and matches entries by exact id, so a hole is never an interface.
- The numbering is greedy, most-implemented interface first and ties by id, and reads at most 8 words of used-slot bits for each entry of each table.

## Context

Issue 291. On the YAML loop of decision 0128 an interface call scanned the receiver's table in the runtime: 14% of the program's instructions, most of them for `CharSequence` and the collection interfaces.

## Evidence

- YAML loop, one pinned core, `hyperfine -N -w 3 -r 30`, two rounds: 680.7 to 589.2 ms and 680.3 to 589.2 ms (13.4% less), checksums equal. `BenchInterfaceCall table` 740.5 to 475.6 ms (35.8% less). `BenchLibrary print` 16.8% less. The other rows of both benchmarks within 0.5%.
- Cost on the YAML loop: its 484 interface tables grow from 12,128 to 14,592 bytes (154 holes); `.text` grows 2.8% (73.8 KB) from the inline sequences; compile time 1.4% more instructions (21.548 G to 21.856 G, minimum of 5).
- An outside review traced every producer and reader of the tables (the library index, the JIT cache, staged fixtures, lambda and array classes, the runtime's own `Object` and `Class` tables, which miss the compare and scan) and found no receiver for which the guard passes and another method loads. Its two findings are fixed: the numbering was quadratic for one table with many interfaces, and no test failed when the length test became `>=`.
- Tests: `an_itable_slot_miss_throws_like_openjdk` (a class recompiled without the interface holds another interface at the slot); `an_itable_that_ends_at_the_slot_does_not_hold_it` (fails with `>=` planted); unit tests of the numbering, among them one table of 5,000 interfaces that reads 5,000 words.

## What is given up

- Table size is not bounded linearly. A class with n interfaces, each also held by a small class of its own, gives the small classes tables of up to n entries, so the tables can take n squared entries in total. Read from the source and not measured; the measured program grew by 2.4 KB.
- An interface whose search finds 8 full words in a row takes a number past every holder, which can leave up to 63 more holes than first fit.
- 2.8% more code and 1.4% more compile time on the measured program.
- A call on a runtime-defined table (`Object`, `Class`) always misses and scans.

## What would reopen it

- A program whose interface tables are a visible share of its binary: cap the slot number, and give interfaces past the cap no slot, so their calls scan as before.
- A measured program where the inline sequence's code size costs more than the scan it removes.
