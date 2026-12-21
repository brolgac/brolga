# 0075: A program's `spliterator()` override reaches `stream()` through a compiler-routed hook

- Status: adopted
- Date: 2026-12-08

## Decision

`Collection.stream()` calls a library hook, `__jrtStream()`. Bundled collections implement it by reading their own storage. For every program class whose `spliterator()` resolves to a method declared outside the bundled library, the compiler adds a `__jrtStream()` that streams `spliterator()`, as the `Collection.stream` documentation describes. The test follows method selection, so it covers an override inherited from a program superclass or from an interface's default method, anonymous and lambda-shaped classes, and classes from other jars.

A program method named `__jrtStream()Ljava/util/stream/Stream;`, virtual or not, is a `ReservedMethodName` finding.

Bundled collections stream what their own `spliterator()` reads, not an overridable `iterator()`, `get()` or `size()`, which is what the JVM does for a subclass that overrides only those.

## Evidence

- A library-only test (`getClass() == ArrayList.class`) made 3-element streams 1.40 times slower, and 2.51 times for an `ArrayList` subclass with no override. A boolean hook would have kept the spliterator path reachable in every program with a stream, because reachability runs before folding. With the hook as the method, the path exists only in a program that instantiates an overriding class.
- 3-element and 1000-element stream benchmarks (`taskset`, hyperfine, same checksums), `main` to this change: `ArrayList`, `HashSet`, `LinkedList`, `List.of`, `TreeSet` and a user subclass within 2%; `Vector` and `Stack` 10% to 22% faster. `ArrayDeque` is 6% and `PriorityQueue` 7% slower on 3 elements (one more object per stream) and level on 1000.
- The compiler from `main` with the new library builds the same bytes as the new compiler on five programs, so the compiler change alone moves nothing.
- `verify_spliterator_streams` runs on every compile and JIT and panics unless each program `spliterator()` vtable entry has the routed hook beside it.
- An independent review found that a `private` or `static` program method of the hook's name passed the first version's check and led to a panic, a dispatch trap or, with proofs trusted, the wrong method. The check now ignores virtuality; four fixtures cover it.
- Fixtures `StreamUserSpliterators`, `StreamOverriddenAccess`, `StreamEntrySetViews` and a jar test match the JVM in default, `unopt` and `notrap`. `just verify` passes.
- Of 172 fixtures that use no stream, 156 keep their functions; the largest growth is 12 KB. The regex engine's four `.stream()` calls became loops so that a regex user does not link stream code.

## What is given up

- 6% to 7% on 3-element `ArrayDeque` and `PriorityQueue` streams.
- One more reserved method name.
- A program with one override links the stream-over-spliterator machinery (49 KB in the measured program).

## What would reopen it

- A measured workload that streams tiny deques or priority queues in a hot loop.
- A second hook of this kind, which would be the time to give routed hooks one general mechanism.
