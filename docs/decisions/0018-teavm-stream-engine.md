# 0018: TeaVM's stream interfaces are imported; its stream engine is not

- Status: adopted (interfaces), declined after measurement (engine)
- Date: 2026-12-05

## Decision

The public stream types come from TeaVM: `BaseStream`, `Stream`, `IntStream`, `Collector`, an edited `Collectors`, and the eight classes they need (`Spliterator`, `PrimitiveIterator`, `OptionalInt`, `OptionalLong`, `OptionalDouble`, and the `Int`, `Long` and `Double` `SummaryStatistics`). The engine underneath is ours. TeaVM's `impl`, `intimpl`, `longimpl` and `doubleimpl` packages stay out.

## Context

Our streams were written a day before TeaVM was chosen as the library base (0001), and they are eager: each intermediate operation runs over the whole input and builds a list. That differs observably from the JVM, so lazy streams are required. TeaVM's pinned checkout has a full lazy implementation, 160 files and 9,857 lines, and the "start from TeaVM" rule says to try it first. It was imported whole on a scratch branch, with 12 call sites pointed at it, and measured against `main` at `bca32cf`.

## Evidence

Behaviour, with the JVM as oracle, the same with the optimizer on and off:

- 12 of 42 sections of the lazy-stream probe differ. `sorted()` sorts in its constructor, so upstream lambdas run before any terminal operation. `iterate` calls its function before emitting the element. `flatMap` never closes inner streams. `onClose` handlers run in reverse order and on every `close`, and a throwing handler's exception is lost. `count()` skips and runs `peek` and `map` in the wrong cases. `findFirst` of a null element does not throw. A concurrent modification is reported early. `parallel().isParallel()` is false.
- 6 of 18 existing stream fixtures differ. There is no single-use rule, and three merged fixes are reverted (`toList` with nulls, `toUnmodifiableMap` identity, `joining` of a null).

Cost, from the final `jrt` IR and from timings on one core of the reference build machine:

| Shape | Dispatches per element | Time against the hand-written loop |
| --- | --- | --- |
| `filter().map().collect(toList())` | 6 to 9 | 1.9× |
| `map/filter/mapToInt/sum` on boxed values | 8 to 9 | 2.4× |
| `IntStream.range().filter().map().sum()` | 3 to 4 | 12.5× |
| `filter().findFirst()` | 6 | 1.7× |

- The collection source costs 4 dispatches per element through `Spliterator`, and each stage costs 2.
- One `filter().map().collect()` pipeline allocates about 23 objects. `Collectors.toList()` builds an `EnumSet` on every call.
- It is slower than our eager streams on both shapes they share: 334 µs against 213, and 210 µs against 109.

Compile budget, both trees measured the same evening:

| Program | Change |
| --- | --- |
| hello | +6.9% |
| gateway | +11.1% |
| exp4j | +4.0% |
| nbody-1 | +2.8% |

hello and the gateway exceed the 5% limit. hello uses no streams, and its generated code is the same on both trees (268 live functions each). Its extra cost is in the front end's lift and reach phases, which process every library class they are given whether or not the program reaches it: 168 added classes cost about 217 M instructions, roughly 1.3 M per class. A stream program's stripped binary grows 4.4%.

## Consequences

- The interfaces give the JDK's exact signatures without our writing them, and the eight dependencies are needed whatever sits underneath.
- The engine is ours to write and maintain: stages pass elements through a `Receiver` (`take` returns whether more are wanted, `done` ends the pass). Its targets are no dispatch per element where the terminal inlines, and about 7 objects per pipeline.
- `Collectors` keeps the current set of collectors, as constant objects, with the result semantics already merged.
- Given up: taking TeaVM's fixes to its engine by re-import.
- The import must not put hello over the compile budget, and its cost on hello is measured alone before merge.
- Compile cost that grows with the size of the library, not with the program, contradicts principle 2. That is a front-end defect to fix in the front end; the engine's class count is not shaped around it.

## As built

Measured on the reference build machine against `main` with the eager streams.

- Behaviour: 129 of 131 JVM probe sections match, including all 12 that TeaVM's engine failed, and every stream fixture matches. The two misses are a `LinkedList` and a `HashMap` changed during traversal: the JVM visits every element and then throws, and our iterator source throws at the next element. The status page names them with a probe.
- Time against the hand-written loop (`tests/benchmarks/StreamBench.java`): 1.15×, 1.45×, 9.6×, 0.75× and 1.03× on the five shapes, against 1.9×, 2.4×, 12.5×, 1.7× and 1.0× for TeaVM's engine.
- Objects per pipeline: 7 engine objects, which meets the target.
- Dispatches per element: 2 to 7, so the target of none is not met. Pipeline construction is not inlined into its caller, so the stage classes are lost, `push` stays virtual and each `take` is an interface call. That is an optimizer limit, recorded as a compiler finding.
- The gateway ran 5.8% slower at first. `perf` put the loss in two short per-request pipelines, a `noneMatch` over a 2-element immutable list and an `allMatch` over a string's characters, and in dispatch, not allocation or the modification check. Array-walking sources for immutable lists and a direct `String` source brought it to +0.5%.
- Compile budget: hello +3.4%, exp4j +2.1%, nbody +1.4%, gateway +8.5%. The gateway's entry was re-recorded: it uses streams, 116 of its added functions are engine and collector code it reaches, and its last 1.5 points are optimizer time for 18 more inlined calls that recover the run time.
- hello reaches no stream code and pays for 137 added library classes, 0.7 to 1.1 M instructions each, in the front end.
- TeaVM's `Collector.of` built its characteristics with `EnumSet`, which made every enum's constants reachable. An array-backed set replaced it.
- Left out: `LongStream`, `DoubleStream`, collectors beyond the five the library had, and parallel execution (pipelines run sequentially, which the API allows).

## Long and double streams

Added 2026-12-06 on the same split: TeaVM's `LongStream` and `DoubleStream` interfaces, our engine underneath, and the eight `mapTo…` bridges between the four stream kinds.

- **The engine is per type.** `Pipe` holds what all four kinds share (the `limit` and `skip` rules). Receivers, stages, sources and terminals are separate for `int`, `long` and `double`, because a generic version would box every element.
- **The double sum comes from probes** (rule of 0026). It is Kahan's compensated sum, with the plain sum returned when the compensated one is NaN. `[1e100, 1, -1e100]` gives 0 and ten copies of 0.1 give 1.0, which rule out the rival methods; 19 hand-built and 40 seeded inputs match. Two variants cannot be told apart by any input tried and are named in the fixture. The rule for combining two partial sums matched 400 of 400 random splits.
- **Cost.** hello reaches none of the 158 new classes and still pays about 0.68 M compile instructions for each: hello is 3.8% above its budget entry and the gateway 3.3%, under the 5% limit. Library additions that add classes are held until the per-class front-end cost is fixed.
- **Parked:** `Random.ints`, `longs` and `doubles`; the summing, averaging and summarizing collectors; exact sizes from primitive spliterators.

## What would reopen it

- TeaVM's engine matching the probe and the fixtures, and dispatching no more per element than ours measures.
- Our engine missing its targets, so that it gains nothing over a repaired import.
