# 0141: `ThreadPoolExecutor` is this library's own and is the pool behind `Executors`

- Status: adopted
- Date: 2026-12-15

## Decision

`ThreadPoolExecutor`, its four handlers and `RejectedExecutionHandler` are written for this project. The package-private `ThreadPool` is removed. `Executors.newFixedThreadPool` and `newCachedThreadPool` return a `ThreadPoolExecutor` on a `LinkedBlockingQueue` and a `SynchronousQueue`, and a program can cast them to it as on the JVM. `newSingleThreadExecutor` returns one behind the methods of `ExecutorService` alone.

- A thread with no task waits inside the queue's own `take` or timed `poll`, because the API documents the queue as the program's. `shutdown` and the setters that leave threads to spare interrupt the waiting threads.
- Before every call into the program (the queue, the factory, a handler, a thread, a hook, a task) the pool's fields are what its getters report. After such a call nothing read before it is trusted, so a size is compared after the last call and before the pool acts on it.
- What the pool takes back out of the queue it takes by identity, through the queue's iterator. Only `remove(Runnable)` is the queue's own `remove`, as documented.
- A thread the factory is making counts towards the sizes and holds off termination. It is not in `getPoolSize`.
- The last thread stays when its keep-alive time ran out and a task is queued.
- Only the documented self-calls are made. `close` is the pool's own method and waits with no time limit, so a pool that cannot terminate gets the deadlock report (decision 0131). It does not call a subclass's `awaitTermination`.
- `AbstractExecutorService.invokeAny` makes each future with `newTaskFor` as it submits it.

## Why

Issue 340. The pinned TeaVM checkout has no executor service of any kind. A wrapper around the old `ThreadPool` could not serve, because that class kept its own queue and parked its idle threads itself, so a queue of the program's had no effect.

Every Java thread runs on one OS thread and switches only at waits and at entries into program code (decisions 0090 and 0135). The pool has no lock. Each method is whole between its calls into the program, and the rules above say what it may rely on across one.

Decision 0137 asks for documented behaviour and not for the JVM's faults. Four faults that an outside review found here are the same on OpenJDK 25, and each breaks a documented result: an accepted task that never runs, a rejected task that runs, a pool that cannot terminate, and a timed call that waits without its limit. They are fixed here and listed as differences.

## Evidence

- Fixtures `ThreadPoolMethods` and `ThreadPoolCallbacks` match OpenJDK 25 in the unoptimized build, the optimized build and the JIT run. Each gave one output in 100 JVM runs and in 20 native runs under gc-stress, optimized and not. `ThreadPoolForgotten` is a cached pool that `main` leaves without a shutdown, with a keep-alive time of 50 ms, and the program ends when that time is over.
- The four executor fixtures that existed before (`ExecutorPools`, `ExecutorFailures`, `ExecutorVirtual`, `FutureOutcomes`) and `CompletableAsync` pass unchanged on the new class.
- An outside review with JVM probes (pull request 356) found seven faults at calls into the program. Four were this library's alone and now match the JVM, each with a case: `purge` removed an equal future that was not cancelled, a queue whose `isEmpty` started a thread took the pool past its maximum, the last thread retired although its timed `poll` had refilled the queue, and `invokeAny` made every future before it ran the first.
- Fixture `ThreadPoolDifferences` holds the eight intended differences, and its comments say what the JVM does in each.
- Test fixture `PoolWithoutTasks` checks that a program without threads links no scheduler, and the symbol tests check that only a program that uses a pool links one.

## What is given up

- The eight differences in `ThreadPoolDifferences`, which the status row lists. Four are the JVM's faults named above. The others are `afterExecute` called once where the JVM calls it twice, `close` as described, a factory that runs the pool's `Runnable` itself, and a second run of a pool thread's `Runnable`.
- A queue of the program's must have an iterator that supports `remove`. A pool on a queue without one throws `UnsupportedOperationException` from `purge`, from `shutdownNow` when `drainTo` left something, and when a task is taken back after a shutdown during `offer`. The blocking queues this library has support it (decision 0139).
- The deadlock report shows an idle pool thread parked in `LockSupport.parkFor`, and no longer in a method named for what the thread is. This amends decision 0131.
- The single-thread executor's class name differs from the JVM's, and it has no cleaner.

## What would reopen it

- Real OS threads (the 0.4 and 0.5 milestones). The pool relies on a method being whole between its calls into program code.
- A program that relies on one of the listed differences, or that gives the pool a queue whose iterator cannot remove.
- A need for the idle thread's old frame name in the deadlock report. That takes a rule in the runtime's choice of frame.
