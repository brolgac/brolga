# 0096: A lock call that only another thread could end throws an `Error` naming the call

- Status: superseded by [0124](0124-locks-park-in-a-queue.md)
- Date: 2026-12-11

## Decision

`java.util.concurrent.locks` is provided for the one-thread runtime of decision 0090. A call that only another thread could end throws `java.lang.Error` with a message naming the call, such as `Condition.await would wait forever: no other thread can end it`. The calls are `Condition.await()` and `awaitUninterruptibly()` with no interrupt set, `lock()` and `lockInterruptibly()` on a lock another `Thread` object holds (reachable only from a shutdown hook after `main` exited holding it), `writeLock().lock()` while the same thread holds a read lock, and `readLock().lock()` while another thread holds the write lock. Timed forms sleep for their limit and give up, as on the JVM.

## Context

On a JVM with one thread these calls hang forever. Issue 149 named a silent hang as the hazard. The pinned TeaVM checkout has no `java.util.concurrent.locks` package, so the two locks and `Condition` are written in `jstdlib` from the API documentation and JVM probes; `TimeUnit` is imported from TeaVM.

## Evidence

- `LocksOneThread` compares hold counts, reentrancy, interrupt rules, the order of checks, exception messages and `toString` forms with OpenJDK 25.0.5.1 in every build mode (`locks_match_openjdk`).
- `LocksWouldWait` and `locks_that_only_another_thread_could_release_throw_an_error_naming_the_call` pin each message. That fixture runs on our build only, because the JVM hangs on it.
- Demand coverage, same jar cache, before and after: reference sites that resolve rose from 205,634 to 207,172 of 218,778; `ReentrantLock.unlock()` alone was 290 missing sites. The 0.1-scope figure did not move.

## What is given up

- A program that would hang on the JVM ends here with a stack trace and a non-zero exit. `catch (Throwable)` can see the `Error`; `catch (Exception)` cannot.
- A shutdown hook that locks a lock `main` exited holding gets the `Error`, where the JVM hangs at exit.
- `StampedLock`, `LockSupport`, `AbstractQueuedSynchronizer`, the queue-inspection members and the JDK's lock-count limits are not provided.

Hanging like the JVM was declined because nothing tells the user why the program stopped. A native abort was declined because it cannot be caught and needs a runtime entry point for a state that issue 161 replaces.

## What would reopen it

Cooperative threads (decision 0090, issue 161). These calls then park and switch, a state with no runnable thread becomes the scheduler's deadlock report, and `OneThreadWaits` and its test are removed.
