# 0157: The stack trace of another live thread is empty

- Status: adopted by the owner on 2026-12-18
- Date: 2026-12-18
- Kind of never: not a "never". #457 captures the traces.

## Decision

`Thread.getStackTrace()` on another live thread returns a zero-length array. It used to throw `UnsupportedOperationException`. `Thread.getAllStackTraces()` lists every live platform thread of the program, with the caller's real trace and a zero-length array for each other thread. Running shutdown hooks are listed. Virtual threads, as on the JVM, and the runtime's internal tasks are not.

`ThreadGroup` and the `Thread` constructors that take one arrive with it (#420). The groups `CarrierThreads` and `InnocuousThreadGroup`, which hold JVM-internal threads, do not exist here.

## Context

The Java 25 documentation of `getAllStackTraces` says: "A zero-length array will be returned in the map value if the virtual machine has no stack trace information about a thread." So an empty trace is an answer a portable program must already handle, and an exception is not.

## Options

| Option | Why not, or why |
| --- | --- |
| Empty traces for other live threads | Chosen by the owner. Allowed by the documentation, and the list of threads is complete |
| Throw when another thread is alive | `getAllStackTraces` would fail in most programs that call it |
| Capture the traces now | Size L, in a runtime that is rewritten for 0.4 and 0.5; filed as #457 |

## Evidence

- `tests/fixtures/ThreadGroups.java`, `ThreadGroupHooks.java`, `ThreadGroupPool.java`, `ThreadGroupHandlerOnly.java` and `ThreadGroupHandlerPriority.java` pass in all three modes against OpenJDK 25. `tests/status/ThreadOtherStack.java` probes the difference.
- The runtime already walks a suspended thread's stack for the deadlock report, so #457 has a starting point.
- A program that starts a thread and uses no group does not link `ThreadGroup`. Its file went from 1,279,920 to 1,267,632 bytes and its `.text` from 702,356 to 698,388, because the `Thread` constructors now look up the current thread once.

## What is given up

A program that prints every thread's stack, such as a watchdog, gets no frames for the threads it did not call from, and no error says so. The status page names the difference.

## What would reopen it

#457, or a program whose behaviour depends on another thread's frames.
