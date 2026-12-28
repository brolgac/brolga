# 0247: Fork/join runs on the engine of the async stages

- Status: adopted
- Date: 2026-12-27
- Issue: #342

## Decision

`ForkJoinPool` and the pool behind `CompletableFuture`'s async stages run on one engine. A pool has a queue for each worker and one for tasks from outside. A `join` of a task that is still queued runs it on the joiner's own stack. Every other wait parks the worker, and another may stand in for it up to the pool's maximum.

- A `join` rethrows the exception object that the task threw.
- The common pool refuses two properties when the program sets them: `java.util.concurrent.ForkJoinPool.common.threadFactory` and `.exceptionHandler`. The other two, `parallelism` and `maximumSpares`, work.
- The common pool's idle workers don't end.
- A program that names no fork/join class links the engine without the public classes.
- A blocked worker is replaced by an idle one. A spare is made only while fewer than `minimumRunnable` workers are unblocked; the common pool's value is 1.
- A task that is handed over again has an entry in the queue for each time, and an entry runs it only if it isn't done.
- The common pool's properties are read once, at the first use of the pool's class.
- A wait with no time limit for a `CountedCompleter` first runs, on the waiting thread, the queued tasks that have it up their chain of completers. `helpComplete` runs the same ones. A subtask that is helped and waits for something its waiter does only afterwards hangs, as on the JVM. A JVM was seen to give up in `helpComplete` when an unrelated task is newest; ours looks further.
- `ForkJoinTask` finds a completer by a type test, so a program without one links no more code.

The scheduled methods aren't part of this step.

## Context

Java threads take turns on one OS thread, so stealing work makes nothing faster here. What programs need is the behaviour: tasks that wait for their own subtasks finish, whatever the parallelism.

The documentation asks that a rethrown exception holds the stack traces of both threads "when possible". That takes a new exception of the same class with the original as its cause, and so a constructor found through a class that is known only at run time. The two refused properties name a class that way as well.

## Evidence

Measured on 2026-12-27 on an i9-13900HX.

- The fixtures named in the status row compare recursion, order, exceptions, cancellation, blocking, shutdown, factories and properties with OpenJDK 25.
- Hello world keeps its size. A program that only calls `CompletableFuture.supplyAsync` grows by 20 KB, from 1,079,608 to 1,100,088 bytes.

## Given up

- The stack trace of a rethrown exception shows the worker's calls alone, without the joiner's.
- A common pool that has been busy keeps its idle workers until the program ends.
- A deadlock in a program's own pool is reported only after its idle workers have ended, 60 seconds with the documented default.

## What would reopen this

- A program that depends on a copied exception, or on one of the two properties.
- Several OS threads for one program. Then the queues need stealing that is safe between them.
