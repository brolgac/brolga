# 0131: Executors and futures are this library's own, and a pool that is never shut down ends with the deadlock report

- Status: adopted
- Date: 2026-12-14

## Decision

- `ExecutorService`, `Executors` (fixed, single, cached, virtual-thread-per-task, thread-per-task), `Future`, `FutureTask`, `CompletableFuture` and `CompletionStage` are written for this project. `Callable`, `Executor`, `ExecutionException` and `CancellationException` are imported from TeaVM.
- An idle thread of a fixed or single-thread pool is an ordinary parked thread. When every other thread has ended or waits, the program prints the deadlock report, which names the idle worker, and ends with status 1, running no hook. A cached pool's idle threads end after 60 s, as on the JVM. Virtual-thread executors and the common pool use daemon threads. A single-thread executor has no cleaner.
- Callbacks of a `CompletableFuture` run in the JVM's order. The API leaves the order open, but the JVM is deterministic there (one output in 100 runs of each probe), so matching it costs nothing a program could not already rely on there.
- Every call from these classes into code a program can override (`Thread.start`, `interrupt`, `isInterrupted`; a `ThreadFactory`; a task; a stage's function; overrides of `FutureTask` and `CompletableFuture` methods; a throwable's `toString`) leaves the pool and the future whole when it throws, by making the state change before the call or restoring it in a `finally` (principle 14). The library hashes and compares none of the program's `Thread` objects.

## Context

Issue 162. One OS thread runs all Java code (0090), and library classes hold their guarantees across task switches (0123 to 0125). TeaVM has no executor or future classes: its `java.util.concurrent` holds the blocking queues, `CopyOnWriteArrayList` and `Flow`, so "start from TeaVM" has nothing to start from here.

A JVM whose program forgets to shut a pool down waits for good, and at a signal runs the hooks and exits with 128 plus the signal. Here nothing outside the program can end the wait, since there are no sockets and no second OS thread, so the choice was between waiting for good in silence and the report 0090 already gives a program that builds the same pool from `Thread` and a queue.

## Evidence

- Differential fixtures against the JVM in the unoptimized build, the optimized build and the JIT run: `ExecutorPools`, `ExecutorVirtual`, `ExecutorFailures`, `PerTaskThreads`, `FutureOutcomes`, `CompletableAsync`, `CompletableStages`, `CompletionOrder`, `CompletionStageDefaults`, and under `tasks/` `FutureDeadlock`, `FutureSignal`, `FuturesWithoutTasks`. Each has one output in 100 JVM runs.
- Test `a_future_or_pool_that_waits_for_good_is_reported_as_a_deadlock`.
- Test `executor_calls_into_a_programs_thread_are_listed`: the calls these classes make on a program's `Thread` subclass must match a list of 17 exactly, so a new call is examined before it lands.
- The callback order was derived from probe programs on JDK 25 only. An outside review ran a further mixed probe (sync and async stages, a throwing `whenComplete`, `thenCompose`, time-outs) on the JVM and through all three modes, and it matched.
- The outside review found five defects, each confirmed by a probe on the JVM and on the build, and the audit that followed found six more. Each has a case that failed before its fix. Two were one pattern, a state change split across a call into program code: `cancel(true)` published the cancellation and then called `interrupt`, and a worker's end hashed the program's `Thread` before it was counted.

## What is given up

- A program that means to stay alive on an idle pool until a signal ends with the report and status 1, and its hooks do not run.
- Differences from the JVM, each on the status page: an unreachable single-thread executor is not shut down by a cleaner; a fixed pool whose factory returns null for its first thread rejects the task where the JVM leaves it queued; `shutdown` does not call `interrupt` on idle threads; a task in the common pool that blocks in a `Condition.await` gets no extra worker; executor `toString` and rejection messages use this library's names.
- A thread-per-task executor whose factory wraps the task and throws before running it never terminates. OpenJDK 25 does the same, so this is no difference (release probe `WrappingThreadFactory`).
- Two cases where the JVM itself breaks its documented behaviour and this library does not follow it: a thread-per-task factory's thread whose `hashCode` throws (the JVM's executor throws or never terminates; this one terminates), and a factory that hands one thread out twice (the JVM reports termination while the first task runs).
- Not provided, each a finding at build time: `ForkJoinPool`, `ForkJoinTask`, `ThreadPoolExecutor`, `ScheduledExecutorService`, `newScheduledThreadPool`, `newWorkStealingPool`, `ExecutorCompletionService`, `CompletableFuture.delayedExecutor`, `completedStage`, `failedStage`, `minimalCompletionStage`.

## What would reopen it

- A wait that something outside the program can end: sockets (0.0.2), or Java threads on more than one OS thread. An idle pool then has something to wait for, and the report gives way to the JVM's behaviour.
- A program that relies on the signal reaching its hooks while a pool idles.
- A callback-order shape that differs from the JVM: the rule rests on probes, and a counterexample becomes a fixture and a fix.

## Amendment, 2026-12-15 (decision 0135, stage 1, issue 325)

A compiled poll that finds the signal no longer stops its task. It begins the shutdown, yields, and returns. From the signal until the process ends every poll yields, so the hooks and the program's tasks take turns. A task still stops for good where the signal finds it waiting for input or output. A program that can reach `Runtime.addShutdownHook` runs as a program with threads (issue 300).

## Amendment, 2026-12-15 (decision 0141, issue 340)

The private pool this decision describes is replaced by `ThreadPoolExecutor`. An idle pool thread now waits inside the queue's `take`, so the deadlock report shows it parked in `LockSupport.parkFor` and no longer in `idleWorkerOfExecutorNotShutDown`. Three differences listed here are gone: a factory that makes no thread for the first task leaves it queued, `shutdown` interrupts idle threads, and `toString` and the rejection text are the JVM's.

## Amendment, 2026-12-15 (issue 329)

A program that has a shutdown hook registered, with every thread waiting for good and the shutdown not begun, prints the deadlock report once and then waits for a signal, as the JVM does. At SIGTERM, SIGINT or SIGHUP the hooks run and the program ends with 128 plus the signal. A pool that is never shut down is one such wait, so "What is given up" no longer lists the idle pool for a program with a hook, and the second reopening condition is met. With no hook registered the report still ends the program with status 1, because the signal would end it with no Java running either way. A deadlock after the shutdown began also ends with the report and status 1, because a second signal changes nothing.

- **Evidence.** Test `a_program_that_waits_for_good_with_a_hook_runs_the_hook_at_a_signal_as_on_openjdk` (fixture `WaitForSignal`, modes `park` and `pool`): the program must still run 500 ms after the report, then print `hook ran` and end with 143 at SIGTERM, as OpenJDK 25 does with the same program. Test `a_program_that_waits_for_good_with_no_hook_ends_with_the_deadlock_report` (mode `bare`).
- **Given up.** A program with a hook that deadlocks by mistake no longer ends by itself. It prints the report and waits, as on the JVM, until a signal.
- **Reopen.** A user who needs the deadlocked program with a hook to end without a signal.

## Amendment, 2026-12-21 (issue 501)

`completedStage`, `failedStage` and `minimalCompletionStage` exist, so "Not provided" no longer lists them. `CompletableFuture.anyOf` given exactly one source keeps returning an ordinary `CompletableFuture`. OpenJDK 25 returns a copy made by the source, so one minimal stage gives a minimal stage, and one future of a program's own subclass gives what its `newIncompleteFuture` makes.

- **Evidence.** The documentation says that `anyOf` returns "a new CompletableFuture that is completed when any of the given CompletableFutures complete, with the same result", and names no class. Two ways to match the JVM were built and measured on optimized, stripped programs. Calling `copy()` on every single source and calling it only on one that is not a plain `CompletableFuture` both add about 5 KB of code to a program that calls `anyOf` and uses no minimal stage. The second makes the fixture `CompletionOrder` 8,192 bytes larger (`.text` +4,928).
- **Given up.** A program that passes one minimal stage to `anyOf` can read the result here, where the JVM refuses. The status page lists the difference, and the test `any_of_a_minimal_stage_returns_a_future_of_its_own` pins it.
- **Reopen.** A program that depends on the class of that result, or a compiler change that removes the copy where no minimal stage can reach it.
