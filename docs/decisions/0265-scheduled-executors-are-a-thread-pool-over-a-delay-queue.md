# 0265: A scheduled executor is a thread pool over a delay queue, and a fork/join pool keeps its delays on a thread of its own

- Status: adopted
- Date: 2026-12-29
- Issues: #339, #342

## Decision

**`ScheduledThreadPoolExecutor` is our `ThreadPoolExecutor` with a `DelayQueue` as its work queue.** A thread with no task waits in the queue until the next task is due. The pool adds only the tasks, the two policies after `shutdown` and the removal of cancelled tasks.

**A `ForkJoinPool` keeps tasks that wait for their time out of its own queues.** One more daemon thread waits for them and queues each when it's due. The pool makes this thread for the first task with a delay, a period or a time limit. The common pool shares it with the time-outs of `CompletableFuture`.

`ForkJoinPool` is part of the same change because the JDK's class implements `ScheduledExecutorService`, and our classes keep the JDK's supertypes.

- A scheduled task remembers its place in the heap, so taking it out needs no search.
- A periodic task that the program forks itself waits more than once. It keeps every wait, and ends them all when it ends.
- What the pool asks about its own state goes to the pool itself, and not to a method that a subclass may override.

## Where the outcome differs from the JVM

The test `scheduled_tasks_differ_from_openjdk_only_where_listed` covers these.

- When a task that `decorateTask` wrapped is cancelled, `remove(Runnable)` gets the wrapped task, because that is what the queue holds. The JVM passes the task from before `decorateTask`.
- If the factory of a `ForkJoinPool` makes no thread for a delayed task, the task is cancelled, as the documentation says.
- `getDelayedTaskCount` leaves out a task that was completed before its time.
- A periodic task that the program forked goes on until it's cancelled or its pool ends.

## Evidence

- Fixtures `ScheduledPools`, `ScheduledRemovals`, `ForkJoinDelays` and `ScheduledDifferences`, compared with OpenJDK 25.
- Taking 8,000 cancelled tasks out of the queue took 286 ms before tasks remembered their place, and 9 ms after (the contributor's measurement on macOS, a development build, one run).
- Sizes of small programs on Linux x86-64, release build, in bytes:

| Program | Before | After |
| --- | ---: | ---: |
| Hello world | 751,136 | 751,136 |
| `CompletableFuture.supplyAsync` | 1,087,808 | 1,087,808 |
| `CompletableFuture.orTimeout` | 1,321,376 | 1,321,328 |
| `ForkJoinPool` with a recursive task | 1,128,816 | 1,132,912 |
| `Executors.newFixedThreadPool` | 1,136,952 | 1,136,952 |
| `Executors.newScheduledThreadPool` | not there | 1,251,688 |

## What is given up

- Taking out a cancelled task that `decorateTask` wrapped needs a search through the queue.
- Code of the program that runs on the thread for delays, such as the action of `submitWithTimeout` or a direct executor behind `delayedExecutor`, holds up every other delay while it waits. The JVM does the same.
- With the longest possible period, a fixed-rate task can keep a task that is behind its schedule from running. The JVM does the same.

## What would reopen it

- Several threads at the same time (milestone 0.7).
