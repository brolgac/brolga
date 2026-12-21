# Concurrency for serverless programs: one carrier thread, or real threads?

Written 2026-12-11 on branch `research-concurrency` from `main` at `957c12b`, for issue 157. Nothing here is implemented. The probes in `reports/concurrency-research/` ran on the laptop with OpenJDK 25.0.5.1, and every size in the design sections is an estimate.

## Question

The serverless row of the direction table needs concurrent network calls, "through `Thread` or virtual threads, whichever is easier to build" (`PROGRESS.md`, "Direction"). Two designs could provide them.

- **Design A, one carrier.** One OS thread runs all Java code. Virtual threads (and, see section 4, platform threads) are stacks the runtime switches between at blocking calls.
- **Design B, real threads.** Several OS threads run Java code at the same time, with per-thread allocation, stop-the-world collection and real monitors.

## Summary

- **Handlers fan out blocking calls and then wait.** In the five handlers read, every one submits blocking tasks to a pool and then blocks on `join`, `get` or `invokeAll`. None uses `sendAsync` or structured concurrency. Three of five use a fixed pool of platform threads (section 1).
- **Structured concurrency is a preview API in JDK 25, 26 and 27**, and decision 0046 already refuses preview class files. It is out of reach for now whichever design wins.
- **One carrier is a configuration the JDK supports and the JDK's own library works under it.** Blocking queues, locks, `synchronized`, `wait`/`notify`, `sleep`, loopback sockets and `HttpClient` all passed with `parallelism=1` (section 2). Three things differ from the default scheduler. A thread that spins on a flag never ends. A blocking file read stops every other virtual thread. A virtual thread that yields in a loop starves a wake-up that came from a timer or from another platform thread.
- **Design A is size L and Design B is size XL**, and virtual threads need Design A's machinery under either choice. Design B adds to Design A and does not replace it (section 3).
- **Recommendation.** Build Design A, run platform threads as cooperative tasks on the same carrier, and keep real threads as a later variant of `JavaThreads` (section 5). A one-carrier JVM is a differential oracle for the schedule, which Design B cannot have.

## 1. What serverless handlers use

### Method

Two measurements and one reading, all on 2026-12-11.

1. **Seven sample repositories**, cloned shallow at the commits below. `reports/concurrency-research/count_handlers.py` finds every module that has a handler class and counts idioms by regex over main sources. A pattern in a comment counts.
2. **GitHub code search** counts, per handler API, the files that also mention an idiom. The counts are approximate and include forks, so they give ratios and not exact totals.
3. **Seven handlers read** (the fan-out code and what surrounds it), found through code search for fan-out idioms. Five are reported below and two more are a cross-check.

### Sample repositories

| Repository | Commit | Modules with a handler | Concurrency idiom in any module | Modules with an HTTP client | Modules with a cloud SDK client |
| --- | --- | ---: | --- | ---: | ---: |
| `aws-powertools/powertools-lambda-java` | `85d3778` | 40 | 1 module with `Executors` (the batch example) | 11 | 14 |
| `GoogleCloudPlatform/java-docs-samples` (`functions/`) | `b23f1a6` | 55 | none | 10 | 0 |
| `aws/serverless-java-container` | `22c5190` | 11 | 1 with `Executors`, 1 with `new Thread` | 1 | 0 |
| `spring-cloud/spring-cloud-function` | `32ae9a8` | 10 | 1 with `Executors`, 1 with Reactor | 1 | 0 |
| `quarkusio/quarkus-quickstarts` | `f784866` | 8 | none | 0 | 0 |
| `aws-samples/serverless-java-frameworks-samples` | `1352ab4` | 2 | none | 2 | 2 |
| `serverless/examples` | `da07916` | 1 | none | 0 | 0 |

Across 127 modules, no module uses `sendAsync`, `CompletableFuture`, a virtual thread or `StructuredTaskScope`. At most five modules in three repositories use a pool, a raw thread or a reactive library. These repositories are samples, so they under-count real handlers. The detection regex also found only 8 Quarkus modules, which is low. The table shows that the typical handler is sequential, and it says nothing about the handlers that do fan out.

### Ecosystem counts

Files that import the handler API, and how many of them also mention each idiom.

| Handler API | Files | `CompletableFuture` | `Executors` | `HttpClient` | `AsyncClient` | virtual-thread executor | `sendAsync` | `StructuredTaskScope` |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| AWS `RequestHandler` | 13,040 | 124 (1.0%) | 82 | 475 (3.6%) | 179 (1.4%) | 5 | 2 | 0 |
| Google `HttpFunction` | 618 | 13 | 7 | 50 | not counted | 2 | 0 | not counted |
| Azure `FunctionName` | 1,508 | 8 | 2 | 47 | not counted | 0 | 2 | not counted |

Other counts on the AWS set were `ExecutorService` 71, `parallelStream` 16 and `Thread.ofVirtual` 1. About 1% of handlers use `CompletableFuture`, and virtual threads and `sendAsync` are close to absent. Virtual-thread use is new, so this describes the code that exists, and it is a weak predictor of the code a project aiming at serverless would attract.

### Handlers read

Each file was read at the latest commit that touched it.

| Handler | What it does | Fan-out mechanism | How it waits |
| --- | --- | --- | --- |
| `govuk-one-login/authentication-api` `BulkUserEmailSenderScheduledEventHandler` (`3bb5c4f`) | Sends one email per user through a notification client | `newFixedThreadPool(PARALLELISM)`, `CompletableFuture.runAsync(task, executor)`, `.orTimeout(...)`, `.exceptionally(...)` | `CompletableFuture.allOf(...).join()`, then `shutdownNow()`. Shared `AtomicInteger` counters. |
| `olvid-io/olvid-aws-server` `SendPushNotification` (`512ce1c`) | Sends push notifications for DynamoDB stream inserts | `newFixedThreadPool(4)` held in a field | `invokeAll(tasks)` |
| `prasa7/aws-order-processor` `OrderProcessorLambda` (`6e458e6`) | Processes an SQS batch | `newVirtualThreadPerTaskExecutor()` in try-with-resources, with a sequential fallback | `Future.get()` per record |
| `aws-powertools/powertools-lambda-java` `SqsBatchHandlerParallel` (`3a7b67b`) | Library example for parallel batch handling | `newFixedThreadPool(2)` passed to `processBatchInParallel` | the library joins |
| `dannormington/aws-cqrs` `DdbEventHandler` (`9601d3d`) | Applies event-sourced records, one future per aggregate | `CompletableFuture.supplyAsync(...)` on the common pool | `allOf(...).join()`, and `.join()` inside each task |

Two more handlers cross-checked the pattern. `villekr/concurrency-eval-java` (`cc0d8b0`) is a benchmark that fans out S3 calls with `supplyAsync` on a virtual-thread executor and `allOf`. `pacnetnetty/audity` `TranscriptionHandler` (`bd78a85`) keeps a static virtual-thread executor. A first code-search hit for `sendAsync` in `gchq/sleeper` was a false positive (a method named `sendAsyncCommit`) and was dropped.

### What the handlers have in common

- **Every fan-out waits.** Each handler blocks its own thread until the work finishes, because the platform returns when the handler returns. The concurrency exists to overlap network latency.
- **The unit of work is a blocking call.** The tasks call blocking SDK clients. Nothing needs more than "run this blocking task beside the others, and wake me when all finish".
- **Pools are the default idiom.** Three of five use a fixed platform pool, one uses the common pool through `supplyAsync`, and one uses virtual threads. A design that throws on a platform `Thread` would reject three of the five unless the library's default thread factory hides the difference (section 4).
- **The library surface needed.** `ExecutorService`, `Future`, `CompletableFuture` with `orTimeout` (which needs a timer), atomics, and blocking SDK I/O.

## 2. What a program observes on one carrier

The flags were `-Djdk.virtualThreadScheduler.parallelism=1 -Djdk.virtualThreadScheduler.maxPoolSize=1`. `reports/concurrency-research/run.sh` runs every probe in both configurations and writes `results.txt`. JEP 444 describes the scheduler and JEP 491 describes pinning.

| Probe | Default scheduler | One carrier |
| --- | --- | --- |
| Four virtual threads, three `yield` steps each | Interleaving differs by run | Strict round robin, `v0:0 v1:0 v2:0 v3:0 v0:1 ...` |
| Eight yielding threads, 40 runs | 40 distinct interleavings | 1 interleaving in 40 runs |
| Eight threads that yield and sleep, 40 runs | 40 distinct | 39 of 40 identical (timer wake-ups race) |
| Spinner on a `volatile` flag, setter is another virtual thread | Finishes | Never ends, whether the spinner spins empty, calls `onSpinWait`, or calls `yield`, as long as the setter was started from `main` or by a virtual thread after a sleep |
| Spinner that calls `yield`, setter started by a virtual thread with no sleep between | Finishes | Finishes |
| Spinner that sleeps 1 ms per iteration | Finishes | Finishes |
| Sleep inside `synchronized`, another virtual thread runs meanwhile | Runs at 58 ms | Runs at 59 ms |
| Contention on one monitor, holder sleeps 200 ms | Waiter enters at 201 ms | Enters at 201 ms |
| `wait`/`notify` between virtual threads | Works | Works |
| Sleep inside a class initializer, another virtual thread runs meanwhile | Runs at 59 ms | Runs at 308 ms, after the initializer ends |
| Blocking read of a FIFO, ticker thread beside it | 11 ticks during the block | 0 ticks |
| Blocking read of a loopback socket, ticker beside it | 11 ticks | 11 ticks |
| 10,000 virtual threads each sleeping 200 ms | 225 to 230 ms | 248 to 259 ms |
| `SynchronousQueue` hand-off of 1,000 items, `ReentrantLock` and `Condition` | Correct sum | Correct sum |
| `HttpClient`, 20 `sendAsync` calls, then 20 blocking `send` calls from virtual threads, against a local server | 168 ms, 57 ms | 143 ms, 65 ms |
| Platform thread started while a virtual thread spins on the only carrier | Runs 5 steps | Runs 5 steps |

Consequences that matter for the design.

- **There is no time slicing.** JEP 444 says the scheduler does not implement it. A virtual thread that loops without a blocking call holds the carrier forever, so a busy-wait on a flag set by a peer hangs. The same code works on the default scheduler because a second carrier is available.
- **`yield` is not fair to outside wake-ups.** The yielding spinner was starved of a setter started from `main` and of one that a timer woke, but not of one a virtual thread started directly. The probes show the effect and do not explain it. The JDK's source was not read.
- **`synchronized` no longer pins on JDK 25.** JEP 491 (JDK 24) made it unmount. The cases JEP 491 still pins are a native frame, blocking inside a class initializer, and waiting for another thread's class initialization. The class-initializer probe shows the first of those.
- **Blocking file I/O pins, and one carrier cannot compensate.** The FIFO probe freezes the ticker. The socket probe does not, because socket reads park.
- **Platform threads are not carriers.** A platform thread ran alongside the spinning virtual thread. On the JDK, the one-carrier setting limits virtual threads only.
- **Library defaults stay on platform threads.** `CompletableFuture.supplyAsync` ran on a `ForkJoinPool.commonPool` worker (a platform thread) in every configuration, including `-XX:ActiveProcessorCount=1`, where `commonPool` parallelism is 1. Parallel streams use `commonPool` and the caller. `HttpClient.sendAsync` continuations ran on `commonPool` workers too. So a JVM on a one-vCPU function still has platform threads and shows them to the program.
- **The JDK's one-carrier mode is deterministic for yield-only programs.** That makes a JVM run with these flags a differential oracle for a one-carrier design (section 5).

Structured concurrency compiled and ran with `--enable-preview` (`StructuredTaskScope.open()`, two forks, `join`), with the same result in both configurations.

## 3. What each design needs

Sizes follow the owner's scale (S, M, L, XL). The invariants are the ones named in `PROGRESS.md` ("ABI & Runtime Invariants") and the decision records.

### Where the code assumes one thread today

| Place | What it assumes |
| --- | --- |
| `execution::JavaThreads::One`, read by `lowering/ops.rs`, `opt/load_elim.rs` and `opt/field_facts.rs` | Monitors reduce to a null check, `monitorenter` shows no other thread's writes, and one function's effects cannot interleave with another's. Adding a variant stops all three from compiling. |
| `JRT_PENDING_EXCEPTION`, `JRT_GC_ALLOC`, `JRT_STACK_LIMIT` (`gc.rs`) | Process-wide statics that generated code reads or writes inline. |
| `GcState` (`gc.rs`) | Thread-local. `collect_locked` walks one frame-pointer chain from the collecting frame up to `stack_top_fp`, then the `top_frame` list of shadow roots, then globals. |
| `ClassInitRecord` (`class_init.rs`) | `CLASS_INIT_IN_PROGRESS` means "in progress on the running thread". The file says a second thread would need an owner. |
| `ThreadLocal`, `InheritableThreadLocal` (decision 0050), atomics and `ConcurrentHashMap` (0064), `Collections.synchronized*` (0053) | One value per instance, plain operations, untested exclusion. A check-mode test fails once `Thread.start` resolves. |
| `Thread` (`jstdlib/java/lang/Thread.java`) | No `start`, no builders. A hook is a `Thread` object that the main thread runs (decision 0081). |
| `limits.rs`, `stack_check.rs` | One stack limit and reserve, armed once, compared in every prologue. |

### Item by item

| Need | Design A, one carrier | Design B, real threads |
| --- | --- | --- |
| **Stack switching** | **M.** A switch routine per architecture saves six registers and swaps the stack pointer. A throwaway C version measured 6.5 ns per switch, 3 µs to map a stack, and 4 KiB committed per parked stack (100,000 stacks). Stack-overflow detection is a prologue compare, so no guard pages are needed and the kernel's per-process mapping count stays out of the way. Stacks are pooled. | **S.** `pthread_create` through `libc`. A parked-thread count of millions is not reachable, and virtual threads still need A's machinery on top. |
| **Non-blocking I/O** | **M.** A readiness poller (`epoll`) and a timer queue feed the scheduler. Sockets are a library item that the serverless row needs under either design (decision 0060 lists `java.net` as out of scope for 0.1). Blocking calls with no readiness form (`getaddrinfo`, regular files) go to helper OS threads that run C code only and never touch the Java heap. That keeps "one thread runs Java". | **S** for a call that blocks one OS thread. A thread per connection costs memory, and a platform-thread server cannot pass the 10,000-sleepers probe the way virtual threads do. |
| **Collector scans parked stacks** | **M.** Each parked stack records its saved frame pointer and its own top. `walk_frames` assumes one monotonic chain bounded by `stack_top_fp`, so it takes a pair per stack. The `top_frame` shadow-root list and `trace_top_fp` become per-stack state swapped at a switch. A switch happens inside a runtime call that returns normally, so `JRT_PENDING_EXCEPTION` is null at every switch and stays a single static. | **XL.** Stop-the-world needs safepoints at loop back-edges (the signal poll of decision 0081 is the nearest existing mechanism, and it is omitted for loops proven finite and cheap), GC-safe regions around blocking calls, and a thread handshake. Stack maps exist only at call sites today. `GcState` stops being thread-local. |
| **Per-thread allocation** | **None.** One heap, one free list. | **L.** `JRT_GC_ALLOC` is read and written by the inline allocation path ("inline fast paths must leave the heap exactly as the runtime would"). It becomes per-thread buffers reached through thread-local storage. Whether Cranelift can address thread-local storage for this target is not verified here. |
| **Pending exception** | **None**, as above. | **L.** Per-thread. Every throwing op polls it inline today. |
| **Locks that park** | **M.** A lock needs an owner, a count and a wait queue, because a virtual thread can park while holding a monitor. No header word exists beyond `class_meta@0`, so the state lives in a side table keyed by object address (the collector does not move objects) or in a new header word. The fast path stays a few instructions. `wait`, `notify` and `park`/`unpark` sit on the same queue, and `java.util.concurrent` locks are Java code over `park`. | **L to XL.** Thin locks with a compare-and-swap, inflation, fences, and the Java memory model for `volatile` and `final` fields. Code generation currently emits plain loads and stores. |
| **Optimizer facts** | **S to M.** `monitorenter` can park, so it must clobber heap facts like a call. `Thread.yield`, `park` and `sleep` are calls and already do. Audit `field_facts.rs` for a constructor that parks after leaking `this`. | **L.** Every rule that treats loads as stable across a call, and every "cannot interleave" premise, changes. Principle 2 (compile time) and principle 5 (measure) both apply to what that costs. |
| **`ThreadLocal`** | **S.** A map on the `Thread` object, selected by the scheduler's current thread. Replaces 0050's classes and deletes the forcing test. | **S.** The same, plus `InheritableThreadLocal` copying at construction. |
| **Class initialization** | **S.** Add an owner and a waiter list, or copy the JDK and forbid a switch while an initializer runs (the class-initializer probe shows the JDK pins there). | **M.** Owner, waiting, and the full JLS 12.4.2 protocol including deadlock between two initializers. |
| **Stack limit and overflow** | **S to M.** `JRT_STACK_LIMIT` is written at every switch, and `STACK_LOW`, the armed reserve and the trace top become per-stack state. `BROLGA_STACK_SIZE` sizes each stack. | **M.** Per-thread limit read from thread-local storage in every prologue, which costs a load on a hot path. |
| **Signals and hooks (0081)** | **S.** A hook is a platform `Thread` that the scheduler runs after `main` stops. The JVM starts hooks together, so the order and "a hook that never returns" differences in 0081's table remain. | **M.** Hooks run concurrently, and a signal needs a target thread. |
| **Time slicing** | **None by default**, which matches the JDK's virtual threads. A poll at loop back-edges that reuses `emit_signal_poll` could preempt. **M**, and its run-time cost is not measured. | **Free.** The OS preempts. |
| **Testing** | **Deterministic.** The probes show a one-carrier JVM gives one interleaving, so the JVM is an oracle for yield-based programs through `assert_differential_parity`. | **Nondeterministic.** Fixtures can only cover programs whose output is fixed by synchronization. |
| **Total** | **L.** Mostly new runtime code and library, with a small compiler change (a new `JavaThreads` variant, and the monitor lowering). | **XL.** It matches `PROGRESS.md`'s "Real threads ... XL" and touches the allocator, the collector, the optimizer and codegen. |

### How the two relate

Virtual threads need stack switching, parking locks and a poller whichever design is chosen, because a virtual thread is a stack the runtime can park. So Design A is the first part of any plan that includes them. Design B adds more carriers to Design A's scheduler. It also adds the platform-thread, allocator, collector and memory-model work, none of which Design A needs. One decision in Design A should look ahead. The lock's state must be laid out so that a compare-and-swap fast path can replace the plain one later without changing the table.

## 4. What a platform `Thread` does in Design A

### The behavior

`Thread.start` on a platform thread makes a task on the same scheduler. `isVirtual()` is false, the thread is not a daemon unless set, and the program does not end until the main thread and every non-daemon thread finish (the JVM's rule). `Thread.sleep`, `join`, `wait`, `LockSupport.park` and blocking queue operations park the task. Priority has no effect.

A fixed pool is then a set of such tasks. `Executors.newFixedThreadPool(4)` creates four platform threads through the default thread factory, runs them on the carrier, and they overlap blocking calls exactly as the five handlers need. The library's `CompletableFuture` default executor can use a thread-per-task executor on the same scheduler, because the documentation does not promise a pool.

### What differs from a JVM

| What | JVM | Design A |
| --- | --- | --- |
| Two CPU-bound platform threads | Run in parallel | Run one after the other |
| A thread that spins on a flag | Works | Hangs unless a preemption poll exists |
| A watchdog thread that sets a flag a compute loop reads | Works | The watchdog never runs while the loop runs, unless a poll exists |
| `parallelStream` | Faster on several cores | Sequential |
| A blocking file read or DNS lookup | Blocks one thread | Goes to a helper thread, so other threads run |
| Priorities, `getAllStackTraces` of other threads | Work | Priority is ignored, other-thread traces need work |

### Is "throw at `Thread.start` unless virtual" acceptable?

Principle 11 says a program that builds here also runs on a JVM and behaves the same, "apart from the differences the status page lists", and that the promise runs one way: a program that runs on a JVM may be declined. So refusing platform threads is allowed by the principle. The cost is the three handlers in five that use a fixed pool.

There is a middle route that matches the principle better than either extreme. Refuse only what cannot run correctly. A program that starts a platform thread is not wrong under Design A, and only a program that busy-waits or relies on preemption is. The first release of threads could refuse a platform `Thread.start` as a finding, which is a compile-time report and not a runtime throw, and relax it when the library's executors are written. That matches the repository's rule that unsupported input is a finding. A runtime throw covers only a `Thread` created by code the compiler cannot see.

A hang is the worst outcome of a cooperative platform thread, because it gives no message. A scheduler that finds every task parked with no timer and no ready descriptor can abort with a message, which is better than the JVM's silent hang. A busy-wait cannot be detected that way, and only the poll fixes it.

## 5. Recommendation

### Build Design A, with platform threads as cooperative tasks

1. **Scheduler, switching, timers, parking monitors, `ThreadLocal`.** Size L. Add a `JavaThreads::Cooperative` variant so the three compile-time matches force every site to be revisited. Write virtual threads, `Thread.start`, `sleep`, `join`, `wait`/`notify` and `LockSupport` on it.
2. **Library on the scheduler.** Size M. `ExecutorService`, `Future`, `CompletableFuture` (with a timer for `orTimeout`), atomics, `ConcurrentHashMap` and the `Collections.synchronized*` wrappers get concurrent fixtures, as decisions 0053 and 0064 require. Take TeaVM's classes first (AGENTS.md), and note that TeaVM's own threads are coroutines transformed at compile time, with a cost that the whole application pays once one reachable method can block (TeaVM documentation). Design A's separate stacks avoid that cost, since no method needs a transformed form.
3. **Sockets and the poller, with helper threads for blocking system calls.** Size L. The serverless row needs sockets under every design.
4. **Optional preemption poll at loop back-edges.** Size M. Measure first (principle 5). Without it, a spin-wait hangs.
5. **Real threads.** Size XL, after the release as `PROGRESS.md` already says. The trigger is below.

Do not copy the JDK's scheduler quirks. The probe shows `yield` starving wake-ups from outside the carrier, which a single FIFO queue that includes timers avoids, and differential tests only need programs whose output the JVM fixes.

### What it gives up

- **Parallel speedup.** A program that splits CPU work over cores runs on one. A Lambda function gets one vCPU at 1,769 MB, and a larger setting up to 10,240 MB gets more (AWS Lambda documentation), so the loss grows with the memory setting. The row-3 games target lists threads as a need, so this design alone does not serve it.
- **Programs that depend on preemption.** Spin-waits and watchdog threads hang.
- **Fidelity of `parallelStream` timing.** The results match, and the speed does not.
- **A blocked carrier from a non-pollable call.** The helper threads cover files and DNS. A foreign call that blocks stops everything.

### What would change the recommendation

- **A serverless workload with parallel CPU work that a measurement shows matters.** That puts real threads ahead of sockets in order.
- **Multi-request instances.** The Lambda FAQ describes Lambda Managed Instances, where one execution environment processes several requests at once. A single carrier serves them with virtual threads but uses one core of the instance. Running one process per core would cover that without threads.
- **The games target moving up.** It lists threads as a need.
- **A measured cost of the preemption poll that is low enough to turn on everywhere.** That would remove the hang caveat for platform threads.
- **A preview feature that matters.** Structured concurrency is preview in JDK 25 (JEP 505), 26 (JEP 525) and 27 (JEP 533, seventh preview). Decision 0046 refuses preview class files, so supporting it means reopening that decision with a flag. It works on one carrier, so the design does not block it.

## What could not be verified

- No prototype exists. The sizes are estimates, and the stack-switch measurement is a C program on x86-64, not the runtime.
- The cost of a loop back-edge poll was not measured.
- Whether Cranelift can address thread-local storage for the inline allocator and pending-exception paths was not checked.
- GraalVM Native Image supports virtual threads by copying stack frames into heap objects (`StoredContinuation` in the `oracle/graal` source, read on `master` on 2026-12-11) and binds virtual threads to platform threads when continuations are unavailable. The source was read, and no GraalVM build was run. Stack copying fits a collector that moves or knows every frame, and it adjusts frame pointers when a continuation resumes on another carrier. Separate stacks avoid that, because a stack never moves.
- The handler sample is biased toward tutorials. The code-search counts include forks and mirror copies and are approximate.
- The `yield` starvation finding is an observation. Its cause was not investigated.
- Probe timings come from one laptop run (determinism from 40 runs per configuration).
- Class-initializer blocking, `Thread.yield` ordering and the common-pool defaults were observed on JDK 25.0.5.1 only.

## Sources

- JEP 444, Virtual Threads. https://openjdk.org/jeps/444
- JEP 491, Synchronize Virtual Threads without Pinning (JDK 24). https://openjdk.org/jeps/491
- JEP 505, Structured Concurrency (Fifth Preview, JDK 25). https://openjdk.org/jeps/505
- JEP 525, Structured Concurrency (Sixth Preview, JDK 26). https://openjdk.org/jeps/525
- JEP 533, Structured Concurrency (Seventh Preview, JDK 27). https://openjdk.org/jeps/533
- TeaVM, Coroutines. https://www.teavm.org/docs/runtime/coroutines.html
- GraalVM Native Image continuations, `StoredContinuation.java` and `ContinuationsFeature.java`, and the virtual-thread issue and pull request. https://github.com/oracle/graal/blob/master/substratevm/src/com.oracle.svm.guest.staging/src/com/oracle/svm/guest/staging/core/heap/StoredContinuation.java, https://github.com/oracle/graal/issues/4920, https://github.com/oracle/graal/pull/4802
- AWS Lambda quotas (memory and CPU). https://docs.aws.amazon.com/lambda/latest/dg/gettingstarted-limits.html
- AWS Lambda FAQ (one request at a time by default, multi-concurrency on managed instances). https://aws.amazon.com/lambda/faqs/
- Handler sources at the commits listed in section 1, on `github.com`.
- Repository records read: decisions 0003, 0006, 0042, 0046, 0050, 0053, 0060, 0064, 0081, and `PROGRESS.md`.

## Files

- `reports/concurrency-research/run.sh` runs every probe in both configurations. `results.txt` holds the output of the run this note cites.
- `reports/concurrency-research/src/` holds the probes (`Ordering`, `SpinFlag`, `Sync`, `Pin`, `BlockingIo`, `Identity`, `Sleepers`, `Handoff`, `PlatformInside`, `Structured`, `Http`, `Determinism`, `OneCpu`, and `switch.c`).
- `reports/concurrency-research/count_handlers.py` and `handler-counts.txt` hold the repository counts.
