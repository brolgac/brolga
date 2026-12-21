# 0138: `ConcurrentLinkedQueue` and `ConcurrentLinkedDeque` are this library's own, over one numbered list

- Status: adopted
- Date: 2026-12-15

## Decision

Both classes are written for this project and share one package-private doubly linked list, `java.util.concurrent.LinkedElements`.

- Every node carries a number that rises from the first node to the last. Numbers given at the front are negative and fall; numbers given at the back are not negative and rise.
- A removed node loses its element and both links at once and keeps only its number. A walk that finds its node removed goes on at the nearest remaining node beyond that number.
- A search, a bulk call and `forEach` are one walk each and never search again.
- `addAll` reads its argument into a chain of its own and joins it on in one step.
- `size` is a kept count, reported as at most `Integer.MAX_VALUE`.
- No public method calls another that a subclass can override.
- An ordered spliterator's `trySplit` hands out a strict prefix and always keeps at least the last element.

The same change corrects two imported classes that tested a collection and then used it as if it could not change in between. `AbstractQueue.remove`, `element` and `clear` go by what one `poll` or `peek` returns. `ReversedDeque.toArray` takes the deque's array once and reverses it.

## Why

Issue 320. TeaVM has neither class, so there was no version to import. All Java code runs on one OS thread and threads switch only at waits (decision 0090). Nothing in these classes waits, so a method can be interleaved only where it calls program code: `equals`, a predicate, an action, the argument's iterator, an element's `toString`. Decision 0137 sets the rule for fidelity: documented behaviour and what is natural beyond it.

The usual weakly consistent list lets a removed node keep its `next` link, so a walk standing on it can go on. One iterator left standing then keeps every node removed after it reachable. Here a removed node keeps nothing a collector could follow.

## Evidence

- Fixtures `ConcurrentLinkedMethods`, `ConcurrentLinkedCallbacks` and `ConcurrentLinkedThreads` match OpenJDK 25 in the unoptimized build, the optimized build and the JIT run. `ConcurrentLinkedMethods` runs 20,000 seeded changes against an `ArrayDeque` with four iterators open. `ConcurrentLinkedThreads` printed one output in 100 JVM runs.
- A program that makes neither class has the same file size and `.text` with and without the three sources: hello 1,070,432 and 566,964 bytes, an `ArrayDeque` program 1,164,640 and 599,012. Test fixtures `ConcurrentLinkedWithoutTasks` and `QueuesWithoutConcurrentLinked` check that a program without threads links no scheduler and that a program using other queues links neither class.
- An outside review with JVM probes (pull request 347) found no walk that repeats, skips a lasting element or throws after a finite number of changes, and no element or list kept reachable by a removed node. It found the `AbstractQueue` fault by a probe: a subclass whose `poll` waits while another thread clears the queue got `null` from `remove()`, where the documentation gives `NoSuchElementException`.
- OpenJDK 25's own `ConcurrentLinkedDeque`, built from a one-element collection, splits that element off and keeps none. The documentation of `Spliterator.trySplit` requires a strict prefix for an ordered spliterator, so here the documentation is followed and the JVM is not (fixture `ConcurrentLinkedDifferences`).

## What is given up

- A subclass that overrides `offer` is not called by `add`, and so on for 16 call pairs that the JVM is seen to make and does not document (fixture `ConcurrentLinkedDifferences`).
- 8 bytes a node for the number.
- A walk whose node another caller removed from the middle finds its place again from an end, in time proportional to the elements before it.
- Node numbers are never given again. Each end has 2^63 of them. A collection that takes more insertions than that at one end is not supported: the order of numbers breaks there.
- A callback that replaces the only element on every call keeps a walk going. The JVM's deque does the same in `forEach`, `contains` and `remove(Object)`; the JVM's queue returns. The documentation promises no progress under endless change, and the status row says so.

## What would reopen it

- Real OS threads (decision 0135's later stages and the 0.4 and 0.5 milestones): the list relies on a method being whole between its calls into program code.
- A program that relies on one of the undocumented self-calls.
- A measured cost of the search after a removal from the middle.
