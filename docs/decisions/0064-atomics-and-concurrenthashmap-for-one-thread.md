# 0064: Atomics and `ConcurrentHashMap` for one thread, with its own iteration order

- Status: superseded by [0125](0125-concurrent-hash-map-and-atomics-hold-across-switches.md)
- Date: 2026-12-08

## Decision

Compiled programs run Java code on one thread (decision 0050), so the atomic classes and `ConcurrentHashMap` are plain single-threaded classes with the documented API.

- `AtomicInteger`, `AtomicLong`, `AtomicBoolean`, `AtomicReference` and `ConcurrentMap` are imported from TeaVM; the four atomics are edited by hand. `AtomicReferenceArray`, `LongAdder` and `ConcurrentHashMap` are written for this project, because TeaVM's map is tied to its own runtime.
- **`ConcurrentHashMap` does not copy the JVM's iteration order.** The owner's rule (2026-12-08): no unordered concurrent collection is bound to the JVM's order, which the documentation leaves open and real threads make non-deterministic. The map iterates in insertion order: chained bins for lookup and one linked list for iteration. Replacing a value keeps a key's place; removing and putting it again moves it to the end. An iterator visits only nodes inserted before it was created, so every traversal ends and sees each key at most once.
- A compute function that writes the key being computed gets `IllegalStateException("Recursive update")`; other keys may change freely.
- The guard test `one_thread_classes_hold_while_no_thread_can_start` fails the day a thread can start, naming every class that relies on one thread. Decision 0050 names this test by its earlier name, `thread_locals_hold_one_value_while_no_thread_can_start`.
- `AtomicIntegerArray` and `AtomicLongArray` are not built: no surveyed library calls them.

## History

The first version (merged 28b971c) matched the JVM's order through eight probe-derived rules; 12,096 maps agreed outside tree bins. It was replaced the same day. Four of those rules had begun from prior knowledge of the JDK, which raised a licence question; none of that code remains.

## Evidence

- Fixtures `Atomics`, `ConcurrentHashMapContract` and `ConcurrentMapDefaults` match the JVM in all modes; they print only facts that do not depend on iteration order, plus a block that iterates while inserting and removing.
- Order depends only on the sequence of operations, never on hash codes, identity hashes, table size or growth, so no build setting can change it (principle 1).
- Against the order-matching version: the map went from 1,242 to 1,080 lines, binaries that use it are 8 to 16 KiB smaller, and 1,000,000 puts and gets take 165.9 ms against 157.6 ms (5% slower). A first cut was 20% slower until the node was shrunk to fit the 64-byte allocation class.
- `AtomicInteger.incrementAndGet` lifts to a field read, an add and a field write.

## What is given up

- A program that prints or otherwise depends on a `ConcurrentHashMap`'s iteration order gives different output from the JVM. `HashMap` still matches (decision 0005).
- Outcomes of a compute function that modifies other keys in ways the JVM resolves by bin placement (lost results) are not matched and not tested.
- 5% on put and get against the earlier version, and 16 bytes per entry for the order links.
- Serial numbers compare by difference, which holds while fewer than 2^31 insertions happen during one traversal.
- Bulk `forEach`, `search` and `reduce` run sequentially at every parallelism threshold.
- When threads arrive (#49), these classes must be rewritten, and the guard test says so.

## Licence

The classes are original work from the API documentation and probes of documented behaviour. Nothing reproduces the JDK's order or internal design.

## What would reopen it

- Real threads (#49).
- A surveyed library that needs `AtomicIntegerArray` or `AtomicLongArray`.
- A measured need for the 5% back: drop the order list and iterate bins, at the price of an order that depends on hash codes.
