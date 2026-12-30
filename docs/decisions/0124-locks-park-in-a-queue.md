# 0124: `java.util.concurrent.locks` park in a queue; orders the API leaves open follow the scheduler

- Status: adopted
- Date: 2026-12-13

This supersedes decision 0096 for programs that can start a thread. For a program that cannot, 0096's rule stays and is restated here.

## Decision

- In a program that can start a thread, `ReentrantLock`, `ReentrantReadWriteLock` and their `Condition`s park in a first-in, first-out queue where the JVM waits. A release frees the lock and wakes the queue's head, which takes the lock when it runs. Monitors keep their direct hand-over (owner decision 4).
- Every guarantee the API pages give holds, each shown by a fixture that passes on the JVM under any legal order:
  - an untimed `tryLock()` takes a free lock even when threads wait, also on a fair lock (the one guarantee shown only natively, by `an_untimed_try_lock_takes_a_free_fair_lock_past_a_queued_thread`, because the JVM cannot be held with a waiter queued on a free lock);
  - a timed `tryLock` honours fairness;
  - a fair lock goes to its waiters in arrival order;
  - `signal` moves the longest waiter into the lock's queue at once, and `signalAll` moves every one, so a signalled waiter goes before any thread that asks for the lock after the signal, and counts as queued, not waiting, while the signaller still holds the lock;
  - a waiter that a signal chose returns as signalled, though an interrupt or its time comes after;
  - a `Condition` wait gives up every hold and takes the same count back;
  - an interrupt during `await` throws only once the lock is held again;
  - a fair reader waits behind a queued writer;
  - a hold past 2147483647 throws `Error("Maximum lock count exceeded")`, read holds and `tryLock` included.
- Where a page leaves the order open, this build does what suits its scheduler, and the status page says so (owner's rule, 2026-12-13: an unspecified, non-deterministic JVM order is not copied):
  - a nonfair lock goes to its first waiter unless a running thread takes it first;
  - a reader waits behind a queued writer on a nonfair lock too, so writers do not starve.
- A lock-order deadlock gets the scheduler's deadlock report, which names the lock each waiter wants and the thread that holds it (#285).
- In a program that can start no thread, decision 0096 still holds: a call that only another thread could end throws an `Error` naming the call.

## Evidence

- Fixtures `LocksContended`, `LocksConditionWait`, `LocksReadWrite` (tests `reentrant_locks_queue_contending_threads`, `condition_waits_match_openjdk`, `read_write_locks_queue_contending_threads`) match the JVM in all modes and printed one output in 100 JVM runs each. Each prints only what the API settles: where the JVM may run a waiter first, the fixture gates it or prints an invariant.
- `LocksConditionWait` asserts, from the signalling thread, that a signalled waiter is queued and no longer waiting (`true 1 0`, as the JVM prints), for a fair and a nonfair `ReentrantLock` and a fair `ReentrantReadWriteLock`'s write condition, and that it takes the lock before a thread that asked after the signal.
- The hold limits and their message come from a JVM probe. No test reaches them: 2147483647 holds take about 6 seconds a lock on the JVM.
- `LocksOneThread` and `LocksWouldWait` still pass unchanged.
- The deadlock-report test's `locks` case.
- Cost: a program with no threads runs `lock`/`unlock` in 2 more instructions per pair than before (+1.9%, +5% time on `BenchLibrary lock`); a program whose threads take turns, uncontended, 30 more (+13%, +17% time on `BenchLibraryThreads lock`).

## What is given up

- A lock waiter's blocker (`LockSupport.getBlocker`) is the lock or the `Condition` itself. On the JVM it is an internal synchronizer object, which a one-off probe printed as `ReentrantLock$NonfairSync` or `AbstractQueuedSynchronizer$ConditionObject`. This is listed on the status page.
- The deadlock report names no lock and no holder for a thread that waits for a condition, a semaphore or a lock held for reading.
- A thread that ends holding a lock leaves it held, as on the JVM, so waiters wait for good and get the report.
- `StampedLock`, `AbstractQueuedSynchronizer` and the queue-inspection members are still not provided (probe `StampedLockUse`).

## What would reopen it

- A program that depends on the JVM's nonfair hand-over order and is shown to be correct under the API's rules.
- Real OS threads.
