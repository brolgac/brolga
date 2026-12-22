# 0133: A signal never stops a task inside library code

- Status: adopted
- Date: 2026-12-14
- Supersedes: the no-stop regions of [0126](0126-a-signal-waits-inside-a-print-to-the-standard-streams.md), and its rule that the other library locks keep the hazard

## Decision

- A program polls for a signal only in its own code: at the head of each of its loops, as each of its functions begins, and where library code calls it. Library code never polls. The compiler places each poll by the frame it stands in after all inlining, so inlining in either direction does not move a poll into library code.
- A task inside library code stops only where it waits: a park, a monitor, `sleep`, `join`, a blocking read or write, an `open`. In a program with tasks, every such wait is a point where the library's objects are whole, because another task may run there and read them (stage 5's switch audit, decision 0125). A task stopped at a wait is a task that never comes back from a switch. That argument holds for programs with tasks only. In a program with a hook and no tasks, the hooks run on top of the stopped frames with `synchronized` compiled away, so a hook that uses the object the program was waiting in can read it half changed (issue 300).
- Where stopping promptly conflicts with leaving library objects whole, whole wins (principle 14, decision 0130). A library loop that runs long with no callback and no wait delays the stop until it ends. The status page lists those loops.
- The compiler checks every poll it emits, and the runtime checks the frame of every stop, so a poll in library code fails the build or aborts the program.
- A hook that joins, for good, the thread that a signal or `exit` stopped ends the program with the deadlock report naming both (issue 303). In a program with no threads that join used to hang with no output. A `main` that returned counts as ended, so a hook's join of it returns, as on a JVM.
- No poll is added after a call from program code into library code. A signal pending when such a call returns is acted on at the program's next poll or wait.

## Context

Issue 296. Before this change every function polled as it began and every loop at its head, library code included. A signal could stop a task halfway through `ConcurrentHashMap.rehash`, and a hook that read the map then missed entries. Decision 0126 had covered only the two standard streams with no-stop regions.

## Evidence

- `a_signal_waits_for_library_code_and_the_hook_sees_it_whole_as_on_openjdk` (`SignalLibrary`, compared with the JVM) and `a_signal_waits_for_library_code_so_the_hook_sees_it_whole` (`SignalLibraryTasks`). The map cases fail 3 of 3 on the parent commit, where the hook misses up to 6,650 of 786,432 entries, and pass on this change.
- 0126's four tests pass unchanged, with the regions removed.
- Loops and recursion still stop: `Signals` `loop`, `recursion` and `reading`, and the `listLoop`, `mapLoop` and FIFO cases.
- A signal that arrives during a long library call and is still pending when the program opens a FIFO stops the program at the `open` (`sortThenFifo`), because the runtime checks before each call that can wait for good.
- Cost, measured against the parent commit on an i9-13900HX: the compile budget's four programs compile in 0.2% to 0.3% fewer instructions; `.text` shrinks in every program measured, by 352 bytes to 13 KB; `BenchLibrary` and `BenchLibraryThreads` run within ±5% in every case but `stdout`, with or without a shutdown hook. The one steady cost is printing to `System.out` from a program with threads, about 23 ns a line (+1.9% instructions), because the region path that skipped the stream's monitor is gone. A program with no threads differs only in runtime code and in one function's register choice.

- A poll after every call into library code was measured and declined (principle 5): up to 3.9% more instructions and 4.3% more time in a program with a hook and threads, 832 to 1,472 bytes of code, for a shorter delay only when straight-line code makes several long library calls in a row.
- `a_hook_that_joins_the_thread_a_signal_stopped_gets_the_deadlock_report` and `a_hook_that_joins_main_returns_after_main_returned_and_reports_after_exit`, the second compared with the JVM for the `return` case.

## What is given up

- A library loop with no callback and no wait delays the stop until it ends: regex backtracking on a hostile pattern, BigInteger arithmetic on huge numbers, sorting or copying a very large array. The status page lists them.
- A task stopped inside its own `compute` function, which `ConcurrentHashMap` calls with the key reserved, leaves the key reserved. A hook that touches the key gets the deadlock report (`a_signal_inside_a_compute_function_leaves_its_key_reserved`).
- In a program with tasks, a task stopped at a wait that holds a lock keeps it: a print blocked on a full pipe, a read blocked inside a `synchronized` reader, a waiter in a lock's queue. A hook that needs the same object gets the deadlock report.
- In a program with a hook and no tasks, a hook that reads from a reader the program was waiting on can read wrong bytes (issue 300, a known defect in 0.0.5).
- At the time of this decision, a signal just before an `open(2)` of a FIFO or terminal could leave it waiting for another signal. The amendment for issue 327 below covers that window. Waiting in `ppoll` unblocks the signals atomically. The [amendment to 0135 for issue 279](0135-at-a-signal-the-threads-keep-running-beside-the-hooks.md#amendment-2026-12-16-issue-279) covers the same window before a blocking `write(2)` to a pipe, socket or terminal.

- The thread a signal stops does not run again, where a JVM lets it run beside the hooks (the `Runtime` shutdown sequence). A hook that waits for it gets the deadlock report where a JVM would let it finish, and its remaining work is not done. This is decision 0090's choice 2, unchanged here; issue 302 asks the owner whether to reopen it.

## What would reopen it
- The owner's ruling on issue 302: if a poll yields to the hooks, the stop described here becomes a switch, and the rule that library code never polls stays.

- Real OS threads, where a signal no longer stops the thread that receives it.
- A program whose stop is delayed long enough to matter by one of the listed loops: give that loop a point where its objects are whole and let it stop there (decision 0147 declines the regex point until such a program is known).

## Amendment, 2026-12-15 (decision 0135, stage 1, issue 325)

A compiled poll that finds the signal no longer stops its task. It begins the shutdown, yields, and returns. From the signal until the process ends every poll yields, so the hooks and the program's tasks take turns. A task still stops for good where the signal finds it waiting for input or output. A program that can reach `Runtime.addShutdownHook` runs as a program with threads (issue 300).

## Amendment, 2026-12-15 (decision 0135, stage 2, issue 326)

No task stops for a signal. A task inside library code still switches only where it waits, and one that waits keeps waiting while the hooks run.

## Amendment, 2026-12-15 (issue 354)

A callback the program creates through a method or constructor reference gets a poll at the head of its synthesized interface method and bridges, even when the target is library code. The poll stands at the reference site in the creating program method. If it shares its first operation with an inlined program target, that program target may supply the poll's source line. A library-created adapter gets no head poll of its own. When a program-created adapter is inlined into library code, a program-entry marker keeps a poll before the callback on every path.

`SignalAdapters` compares all listed reference cases with OpenJDK in optimized and unoptimized builds. Bound, unbound and constructor cases also run in the JIT. A planted missing adapter head poll or missing poll before an entry marker fails compilation. A program that cannot register a hook keeps its bytes. A hook program pays a byte load and branch at each retained poll, and some inlining orders keep two polls. The cost has not been timed. A library loop with no program callback or wait still delays signal handling (decision 0147 for regex); loop back-edge preemption remains declined (0145). Measure the adapter cost if a program shows a regression.

## Amendment, 2026-12-16 (issue 327)

With a hook registered and working timers, one handled `SIGHUP`, `SIGINT` or `SIGTERM` just before a blocking FIFO or terminal open suffices to start shutdown. This holds for ordinary native programs and `--run`. An ignored signal stays ignored. Library code still never polls.

When hook registration is reachable, even if it never runs, the compiler selects separate runtime entries to install the hook runner, open a file and release held signals. This keeps the timer code out of programs that cannot register hooks. For each handled signal the runtime tries to create a timer and keeps it for later use. Before each open attempt the runtime acts on a pending signal. With a hook registered it then sets a flag and checks again. Paired fences order that check and the handler's look at the flag. If the signal came too late for the check, the handler arms a one-shot timer for the same signal 20 ms later. A tick can interrupt the open. The handler recognizes `SI_TIMER` and rearms only while an open still has a pending signal to act on and shutdown has yet to begin.

The flag covers one attempt. The runtime saves any error, clears the flag and asks armed timers to stop before retrying, checking the descriptor or yielding to hooks. An open that receives no signal needs no timer call. After shutdown begins, a failed `stat` interrupted by a signal is retried when deciding whether the open can block. A successful `stat` stands whatever `errno` holds. Repeated interruptions can delay the start of the one-second allowance for ready hooks before that attempt. Replacement of the path after the check can defeat it. An open that blocks other tasks after the allowance remains issue 163 ([0135](0135-at-a-signal-the-threads-keep-running-beside-the-hooks.md)).

If the system refuses to create, arm or rearm a timer, a signal just after the last check can leave the open waiting for completion or another signal. A refused stop or an already queued tick can interrupt an unrelated call. Later runs in the same process keep the handler that recognizes ticks whenever a timer exists, unless the signal is ignored. A real signal of the same number can merge with a queued tick and be lost. The handler also treats a host's own `SI_TIMER` as a tick. If the host replaces the handler, it owns that interval. With several native threads a signal can reach a different thread and an arm can race a stop. Revisit delivery and timer ownership before promising progress in such hosts.

`OpenWindow` forces each signal once just before a FIFO open. The hook runs and the exit status matches OpenJDK in optimized and unoptimized builds and under `--run`. Other cases force timer refusals and interrupted file checks. A trace of the two-run test shows a late tick delivered during the next run without starting shutdown. In a Linux x86-64 comparison against 6ff291a, all 485 programs without a hook runner produced identical whole binaries in each optimization mode. All 40 with a runner gained the timer imports. Each pair used the same class files. Four of the 529 inputs failed to compile in isolation with `javac` and were excluded.

## Amendment, 2026-12-22 (issue 543)

`System.exit` and `Runtime.halt` act on a pending signal, as a poll and a wait do. `exit` begins the signal's shutdown and stops its caller, so the status is the signal's and it waits for the hooks.

`halt` begins the shutdown and lets the ready hooks run for one second, the allowance an `open` already gives them (issue 327). It then halts with its own status. When every hook ends first, the status is the signal's, and when a hook calls `halt` it is that hook's. A hook can hold the only thread that runs Java in a call that does not return. A helper thread, which runs no Java, then ends the process with `halt`'s status 1.1 seconds after the call. When the system refuses that thread, `halt` runs no hook. After a suspend, or on a machine with too much to do, the helper can end the process before the hooks had their second. `halt` documents that no hook runs, so that end is correct too.

On a JVM those hooks have been running since the signal came. A hook that sleeps, waits for input or runs past the second is cut, where a JVM that ran it during a long library call may have finished it.

Two cases are outside this. A `halt` reached after the shutdown has begun ends at once. A hook that holds the thread before the program reaches `halt` keeps it from being reached (issue 163).

`a_pending_signal_at_exit_or_halt_ends_the_program_as_on_openjdk` compares both calls with the JVM.
