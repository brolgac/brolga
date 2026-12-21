# 0126: A signal waits while a thread is inside a print to the standard streams

- Status: adopted. Superseded by [0133](0133-a-signal-never-stops-a-task-inside-library-code.md) for the no-stop regions; the slow-reader case stands.
- Date: 2026-12-13

## Decision

- In a program whose threads run as tasks, each call on `System.out` and `System.err` as the library made them runs as a no-stop region: a signal that arrives during the call stops the thread as the call returns, not inside it. So no thread stops holding a standard stream, and a shutdown hook can print.
- A region whose write waits for a reader ends its hold at the wait, because the reader may never come. The thread then stops inside the print, holding the stream, as every print did before the regions. A hook that does not print to that stream runs and the program ends with the signal's status, as on the JVM. A hook that prints to it gets the deadlock report, where the JVM finishes the print and then runs the hook, or waits for ever if nobody reads.
- A region contains no program code. `println(Object)` and `print(Object)` convert their argument before the region, as the JVM converts before it locks. `printf` and `format` are a region only when every argument is null, a string or a boxed primitive; otherwise they call `toString` under the stream's lock, as the JVM does, and a signal may stop the thread there.
- Only those two streams. A stopped thread keeps every other lock it holds (0081 and stage 4's rule), the library's included: `Vector`, `Hashtable`, `StringBuffer`, the synchronized wrappers, the readers and writers, `java.util.logging` handlers and the parking locks. A hook that needs one of those gets the deadlock report.
- A program with no threads links none of it. Its signal handler, its polls and its code are unchanged.

## Context

Issue 199 gave `PrintStream` the lock the JVM takes around each call. A signal stops the task that polls it (0081), and a poll sits in the prologue of most library functions. A signal during a print therefore stopped the thread inside `System.out`'s monitor, and the hook's `println` waited for good. Before the regions, two signal tests failed 193 times in 200 under load.

## Evidence

- Runtime tests `a_signal_inside_a_no_stop_region_waits_until_the_hold_ends`, `each_context_keeps_its_own_no_stop_region_across_switches` and `a_wait_ends_on_a_held_signal`.
- Test `a_signal_while_a_print_waits_for_a_reader_who_never_comes_runs_the_hooks`: nobody reads standard output, the hook prints to standard error, and the program ends with 143 after the hook, as the JVM does.
- Test `a_signal_while_a_print_waits_for_room_stops_the_thread_inside_it`: the thread stops inside a print that waits, and a hook that prints to the same stream gets the deadlock report.
- Test `a_signal_in_a_printed_argument_s_to_string_stops_before_the_print` (a `toString` that loops is still stopped) and `a_signal_in_program_code_under_a_library_lock_leaves_the_lock_held` (the `format` and `Vector` limits, as the deadlock report).
- The two signal tests that flaked passed 200 of 200 under load (`nproc` busy loops, 4 runs at a time).
- Cost: none for a program without threads (equal instruction counts for Hello, `BenchLocks` and one-thread printing; one function 2 bytes shorter by register choice, from the arm fold). A cooperative program printing to `System.out` runs 4.3% longer (about 19 ns per line) while executing 1.9% fewer instructions.

## What is given up

- A print that waits for room when the signal comes, even for a moment, stops holding the stream. A program that writes much to a slow reader, with a hook that prints to the same stream, can get the deadlock report where the JVM finishes the print. Avoiding it needs the scheduler to wait on the descriptor as it waits on a monitor.
- The other library locks keep the hazard. A signal can stop a thread inside them, and a hook that needs the same object gets the deadlock report.
- A stream the program makes, or sets with `System.setOut`, is not covered.

## What would reopen it

- Issue 279: the scheduler waiting on a descriptor as it waits on a monitor. A print that cannot make progress would then park, hooks would run, and the print would resume, which removes the slow-reader case above and the window in which a signal that arrives just before a blocking fallback write is held until the next signal.
- Real OS threads, where a signal no longer stops the thread that receives it.
- A program that hits one of the uncovered locks in a hook: extend the regions to that class, after checking it calls no program code under its lock.
- A program whose hook prints to a stream that a slow reader keeps full: let the scheduler wait on the descriptor, so the hooks run while the print waits and it finishes when the reader comes.

## Amendment, 2026-12-15 (decision 0135, stage 1, issue 325)

A compiled poll that finds the signal no longer stops its task. It begins the shutdown, yields, and returns. From the signal until the process ends every poll yields, so the hooks and the program's tasks take turns. A task still stops for good where the signal finds it waiting for input or output. A program that can reach `Runtime.addShutdownHook` runs as a program with threads (issue 300).

## Amendment, 2026-12-15 (decision 0135, stage 2, issue 326)

A thread whose print waits for a reader when a signal comes keeps waiting there and holds the stream. A hook that prints to the same stream waits for that print to finish, as on the JVM. The two tests named in the evidence now check this under the names `a_signal_while_a_print_waits_for_room_finishes_the_print_before_the_hook_prints_as_on_openjdk` and `a_signal_in_a_printed_argument_s_to_string_leaves_the_stream_to_the_hook`.

## Amendment, 2026-12-16 (issue 279 scope)

The “What would reopen it” reference to issue 279 above predates the split of descriptor scheduling from the pre-write signal window. Ordinary reads and writes that block every thread, including the slow-reader case, now belong to issue 163. Issue 279 retains only a signal missed just before a blocking fallback write; it follows the open-window mechanism of issue 327. The stage 2 amendment above still describes the behavior when a signal arrives after a print has begun waiting.
