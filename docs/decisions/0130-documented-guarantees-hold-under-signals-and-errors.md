# 0130: Documented guarantees hold under signals and errors

- Status: adopted
- Date: 2026-12-14

## Decision

What the JDK API documentation and the JLS guarantee still holds while a signal is handled, during shutdown, and after an exception or error. The one exception is a `VirtualMachineError`, such as running out of memory or stack in the middle of an operation: integrity after one is best effort, as on a JVM. Every other `Error` and every exception keeps the guarantees, and any other break is a defect. Where one OS thread means a program cannot make progress as it would on a JVM, the status page lists the difference and the program ends with a report, never with silently wrong state. When a guarantee conflicts with stopping promptly or with speed, the guarantee wins. This is design principle 14 in `AGENTS.md`.

The promise is the specification's, no more. A class the documentation calls unsafe for use from several threads gets no guarantee here either, though in practice it is covered by the rule that follows.

## Context

Cooperative threads stage 5 (issue 199) accepted that a signal could stop a task in the middle of a library operation. For a synchronized class a shutdown hook then gets the deadlock report. For `ConcurrentHashMap`, which relies on no other thread running until the current one waits (decision 0125), the hook could read a map half moved, where the class's documentation says "Retrievals reflect the results of the most recently completed update operations holding upon their onset." The stage recorded that as given up. The owner ruled on 2026-12-14 that it is not acceptable: how fast a program stops is not a top priority, and avoiding data corruption and acting predictably is.

## The exception

The owner's ruling on the same day: integrity after a `VirtualMachineError` is best effort. An `OutOfMemoryError` can arrive in the middle of any operation that allocates, and a `StackOverflowError` in the middle of any that calls, and the JDK's documentation makes no promise about an object's state after either.

The exception is not all of `Error`. An error thrown at a defined point keeps the guarantees: when a `compute` function throws `AssertionError`, the mapping is left unchanged, as the class's documentation says for any exception the function throws.

Best effort can be improved case by case, and a stronger result is welcome where it is cheap: an operation that allocates everything before it changes anything fails whole, and a library section that calls no program code needs a known amount of stack, which could be checked once on entry (not built; decisions 0094 and 0099 are the existing work on memory).

A program that cannot make progress as it would on a JVM, because one OS thread runs all Java code, is a different matter from a broken guarantee: nothing wrong is observed, the program ends with a report, and the status page lists it (decision 0090's deadlock report).

## Consequences

- Issue 296: a signal never stops a task inside library code. It supersedes the part of decision 0126 that says the other library locks keep the hazard, and refines choice 2 of decision 0090.
- A brief or a review may cite principle 14. A record's "What is given up" may not list a documented guarantee as lost without the owner's ruling and a row on the status page.
- A reported deadlock is an acceptable outcome under this principle. A silently wrong read is not.

## What is given up

Promptness. A signal can wait for a library operation to finish before the hooks run.

## What would reopen it

Nothing foreseen. Real OS threads (0.4 and 0.5) change how the guarantee is met, not whether it is owed.
