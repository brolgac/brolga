# 0135: At a signal the program's threads keep running beside the hooks

- Status: adopted; stages 1 (issue 325) and 2 (issue 326) built, and issue 279's pre-write signal window closed; waits for the console, a pipe or a FIFO amended on 2026-12-29 (issue 163), and open for programs with a shutdown hook (issue 1130)
- Date: 2026-12-14

## Decision

- Decision 0090's choice 2 is reopened. A thread that sees a pending signal begins the shutdown and keeps running. The hooks run as tasks beside the program's threads, and the program ends when the hooks end, as the `Runtime.addShutdownHook` documentation describes.
- A program that can reach `Runtime.addShutdownHook` is compiled as a program with threads, so its monitors are real (issue 300).
- The compiled poll becomes a call that returns, at which the task may switch. The optimizer, the stack maps and IR verification treat it so (issue 325).
- Shutdown has its own scheduling rule. Hook tasks run before ordinary ready tasks, and program polls stay switch points while any hook is unfinished. Every place that sees a signal uses one shutdown-begin operation that leaves its task alive (issue 326).
- A read or write that blocks every task stays a listed difference until the scheduler waits on descriptors (issue 163).
- Principle 14 covers signals, shutdown and errors. A library method that is missing or wrong with no signal or error involved is a library gap, tracked on the status page.

## Context

The owner's ruling of 2026-12-14, on issue 302. Principle 14 was adopted that day, and its audit (`reports/` is not committed; the cases are in issue 302) found that stopping the signalled thread for good lets a hook read state that thread left half-updated: under a monitor, in a computation, in a static initializer, and in any hook program with no other thread, which is compiled without monitors. Releases 0.0.4 and 0.0.5 list this as a known defect.

## Evidence

- An outside design review was asked to attack the proposal and concluded "adopt with named changes". Three of its findings changed the plan, each confirmed in the source: `stop_if_signalled` and the idle scheduler reach the same non-returning stop as the poll; a first-in first-out scheduler with the flag cleared at the start of shutdown lets a spinning task starve the hooks after one yield; and the poll is emitted as a call followed by a trap, so making it return changes a compiler invariant.
- Probes on OpenJDK 25, each with a SIGTERM sent after the program printed that it was ready. A hook reading a pair written under a monitor printed both values new, never one. A hook waiting for a monitor that `main` held through a sort of 20,000,000 integers entered after the sort. `main` printed between a hook's first and last line, and `main` returned while a hook ran. A second SIGTERM changed nothing. `main` holding a monitor for good while a hook wanted it could be ended only by SIGKILL.
- Cost of compiling a hook program with monitors, measured on `BenchLibrary` against the same program without: `ReentrantLock` 3.20 times, `StringBuffer` 2.06, `HashMap` 1.23, standard output 1.15, `Hashtable` 1.10, `print` 1.05, and 152 KB of binary. The review showed the first figure is not inherent: the uncontended pair calls `Thread.currentThread`, a runtime call in a program with threads, on lock and on unlock.

## What is given up

- A program that registers a hook pays for real monitors, at the figures above until the lock path is made cheaper.
- A program whose thread holds a lock for good while a hook wants it no longer ends with the deadlock report at a signal. It ends only at SIGKILL, as on a JVM.
- Output of hooks and of the program's threads can interleave during shutdown, as on a JVM.

## Declined alternatives

- Stopping the thread for good, but only where it holds no monitor and runs no static initializer. It still breaks the documented sequence, and it misses exclusion that is not a monitor: `ReentrantLock` ownership and the concurrent map's compute reservations.
- Real monitors only for the classes a hook can reach. Contention is between two operations on one object, the holder's method need not be reachable from the hook, and a monitor operand can be declared as `Object` or an interface (decision 0104).
- Eliding the monitor of an object proven never shared with a hook is sound and is left as a later optimization on top of this decision.

## What would reopen it

- Real threads (the 0.4 and 0.5 releases) replace the scheduling rule; the decision's first bullet then holds by construction.
- A measured cost on hook programs that the lock path cannot bring into proportion.

## Stage 1 as built, 2026-12-15 (issue 325, with issue 300)

- The poll is an op of the `java` dialect, `java.poll_signal`, placed once, just before load elimination, by the unchanged placement rules of decision 0133. Load elimination, the no-switch analysis and the proof checks treat it as a call at which other tasks run.
- The inliner records every entry from library code into program code as `java.program_entry`. Placement puts a poll before each one, and lowering fails the compile when one has no poll before it or when a program function does not begin with a poll. The record is made at the call site, so the check does not depend on which ops of the callee survive.
- A program that can reach `Runtime.addShutdownHook`, even through a library and even if the call never runs, is compiled as a program with threads.
- When the signal is found and no hook is registered any more, the polling task stops and the process ends with 128 plus the signal.

Evidence.

- 436 of 436 fixtures and benchmarks that cannot register a hook build to the same bytes as before the change. The compile budget is unchanged for them.
- A hook program pays for being a program with threads: `BenchLibraryHooked` runs 1.0 to 4.4 times as long as before (buffer 2.0, map 1.2, table 1.2, stdout 1.1, lock 4.4, which issue 333 owns). The polls themselves and their stack-map spills cost nothing measurable on it.
- Three outside reviews with builds and runs. The first found no stale read across a poll, sound stack maps and a correct save of the pending exception, and two hangs. The second and third found two more shapes of the first hang. Each shape is a case of fixture `SignalSwitch` now, and test `a_callback_entered_with_no_poll_fails_the_compile` shows the check failing for each with the placement fault planted.
- Release 0.0.5 already had the first hang: an optimized build of a hook program whose only loop is a library loop calling an inlined callback ignored SIGTERM.

Given up in stage 1, for stage 2 (issue 326) unless named otherwise.

- After the signal every poll yields, so a hot loop pays a scheduler round trip per iteration until the hooks end.
- A task that the signal finds waiting for input or output still stops for good and keeps its locks.
- A shutdown begun by `exit` or by the last thread ending leaves the polls quiet.
- An endless library loop whose callback is a method reference to a library method holds no program code and no poll, and never sees the signal (issue 354). A lambda in its place is polled.

## Stage 2 as built, 2026-12-15 (issue 326)

No task stops for a signal any more. What stage 1 left stopped, a task that the signal found waiting for input or output, now keeps waiting while the hooks run.

- **Turns.** Once the shutdown of a program with a hook has begun, polls stay switch points for the rest of the process and each reads the monotonic clock. A task runs for a slice of 10 ms, then puts ready hook tasks ahead of the other ready tasks and yields. A hook that yields goes to the tail. No runtime thread keeps the clock (ruling of 2026-12-15). Every place that sees a signal (a poll, a wait, an open, an interrupted call) begins the shutdown through one operation and keeps its task alive.
- **Waits.** During the shutdown a wait for a descriptor or a time lets the other tasks run: it yields at each slice end and whenever another task is ready, and waits at most one slice at a time. A hook that sleeps can therefore wake up to one slice late. Before the shutdown a wait still holds the thread (issue 163).
- **Opens.** An open of a FIFO, a terminal or another character device cannot be polled and can wait for good. It lets ready hooks run first, for at most one second. A hook still running after that second, or one that sleeps, stops for as long as the open waits; this is the issue 163 case and the bound does not protect against it. The file's type is read before the open, so another process that replaces the path in between can make an open wait with no hook having gone first, or give way for a second without need. Regular files and folders open at once.
- **Writes.** A write that has to wait sends a copy of its bytes as they were when the call began, so another task cannot change them meanwhile. The copy is made in the runtime and covers every caller. With no memory for the copy the write throws `OutOfMemoryError`, and for that the two write entries may throw in every program: compiled code tests for a pending exception after each native write (19 bytes in `System.out`'s write; prints measured no slower).
- **Closes.** A close of a descriptor takes effect when the reads and writes under way on it end, so its number is not reused under a task that waits. `close` returns at once and reports success, and the result of the later `close(2)` is dropped. The JVM also keeps the file open under a transfer after `close` returns (probe: 12 of 12 runs, both directions, fixture modes `closedOnlyReader` and `closedOnlyWriter`).
- **Library state.** Where a library method holds a lock across a wait on the JVM, it does here (`Console`, `LineNumberReader`). Two threads that share a stream whose class documents no thread safety, such as a `readInt` on one `RandomAccessFile`, race as they do on the JVM (decision 0137).
- **Hooks.** A hook cannot be removed once a signal is pending.

### Evidence

- `the_shutdown_sequence_matches_openjdk_in_each_case` compares each mode of `ShutdownSequence` with the JVM, plain and with a collection on every allocation.
- A poll during the shutdown costs 15 ns per iteration against stage 1's 67 ns with a sleeping hook, and 31 ns against 193 ns with a spinning one. Read and file paths of a program with no hook are unchanged.
- Two outside reviews. The first ran programs and found five faults, all fixed with fixture cases. The second read the fixed tree and found the unbounded copy.

### What is given up

- An error that only `close(2)` reports is lost when the close was deferred.
- An `OutOfMemoryError` from a write can follow an earlier part of the array that already went out.
- A library loop with no poll is still not bounded by the slice (issue 354).

## Amendment, 2026-12-16 (issue 327)

The [amendment to 0133](0133-a-signal-never-stops-a-task-inside-library-code.md#amendment-2026-12-16-issue-327) covers a signal just before a blocking open and the limits of the timer that interrupts it. The one-second allowance for ready hooks still applies before each attempt. Once the open blocks, a hook that still needs to run can wait as long as the open (issue 163).

## Amendment, 2026-12-16 (issue 279)

The runtime protects blocking writes to pipes, sockets and terminals through the standard streams and file streams. It also protects a write when it cannot determine the descriptor's type. Known regular files and block devices bypass this mechanism. With a hook registered and working timers, one handled signal just before or during a protected write suffices to start shutdown.

- **Before the call.** The runtime publishes the attempt and then checks for a pending signal. A signal found there cancels the attempt, and no call is made.
- **During the call.** A later signal arms the timer described in the [amendment to 0133](0133-a-signal-never-stops-a-task-inside-library-code.md#amendment-2026-12-16-issue-327), whose limits apply here too. If the system refuses to create, arm or rearm the timer, the write can remain blocked until it completes or another signal interrupts it.
- **During a signal's shutdown.** Immediately before each protected attempt by a task other than a hook, the runtime checks whether a hook or its starter is ready. If so, it arms the timer for the signal that began shutdown. After cancellation, interruption or a short write, the writer gives a ready hook a turn before retrying. It copies the bytes before yielding and advances only by the count already written.
- **Left alone.** A hook's own write never arms a timer. Neither does a write during a shutdown begun by `System.exit` or by the end of the last non-daemon thread.
- **Whole messages.** When the runtime cannot ask for a descriptor's type, it offers the whole range in one call. After cancellation or `EINTR`, it retries that whole range without checking the type again or waiting for room first. Asking for the type again after an interruption could cut one datagram into several.

If no hook was ready at the check, a hook that becomes ready after the write blocks can still wait for it (issue 163).

The compiler selects separate write entries for a program that can register a hook, as it does for opens. Against `ede6d57`, 487 programs without a shutdown runner had identical stripped executables and imports in both optimized and unoptimized builds. In a `--no-strip` build the numbers in some compiler-made names for unwind tables (`GCC_except_table<N>`) differ, and nothing else in the symbol listing does.

`a_signal_just_before_a_blocking_write_runs_the_hook` and `a_ready_hook_interrupts_another_threads_blocked_write` compare the result with OpenJDK in both optimization modes and under `--run`. The JVM supplies the exit status and output. The compiled runs use a shim to control when the write blocks.

Removing the hook's turn stalls both datagram tests in `WriteWindow` until the test drains the socket. Skipping the pending-signal check lets a write proceed where `an_attempted_write_leaves_no_tick_wanted` requires cancellation. Asking for the descriptor's type again after cancellation or `EINTR` splits a 12,288-byte datagram and makes the full nonblocking pipe test time out instead of returning `EAGAIN` (`a_datagram_whose_write_moved_nothing_stays_one_message` and `a_full_pipe_after_a_write_that_moved_nothing_gives_eagain`).

## Amendment, 2026-12-16 (issue 372)

During shutdown, a task giving way through a slice poll, a sliced wait or the open give-way loop sets the next task's deadline before yielding. On returning from that yield it starts its own 10 ms slice, even if the task that ran in between overran and then called `Thread.yield`. A direct `Thread.yield` or a wake from a block does not renew the slice by itself. The waits and the open's absolute one-second cutoff are unchanged, and #279's room check after a hook's turn stays. The renewal gives no general bound on fairness or wall time, because preemption can use up the new slice before the next check.

Before the change, a hook that sorted and then called `Thread.yield` used up a waiting writer's turn, so a writer blocked on a full pipe gave up with 65,536 of 262,145 bytes written while the JVM wrote them all and exited with 143. `a_yielding_hook_leaves_a_waiting_writer_a_slice_as_on_openjdk` and `a_yielding_hook_leaves_a_waiting_writer_a_slice_without_java_optimization` compare with OpenJDK. Each failed 5 of 5 runs on the parent and passed 5 of 5 on the change, in both modes on a loaded host. Removing only the new store gives the parent's short output. A control in which the hook polls instead of yielding passes on all of them. Against `f18e4fd0`, 492 programs without a shutdown runner had identical stripped executables, imports and symbol listings in both optimized and unoptimized builds.

A flag that renewed the slice only for waits was declined, because it gives a task that resumes at a poll no time.

## Amendment, 2026-12-29 (issue 163)

A thread that waits to read, write or open the console, a pipe or a FIFO now stops only itself. Before, it stopped every thread. The call runs on a helper thread, and the Java thread that made it is set aside until the call returns.

This holds for a program that has threads and can't register a shutdown hook. A program that can, through its own code or a library's, or that calls `File.deleteOnExit`, keeps the earlier behaviour: such a wait stops every thread until a shutdown begins (issue 1130).

**Why programs with a hook are left out.** A first version covered them too, and 29 tests of what happens at a signal failed. One failure was wrong output. While a write waits during a shutdown, a hook runs, and it may change the array that is being written. The rest of the write then came from the changed array. With the earlier behaviour kept for these programs, all 29 pass.

**What it costs.**

| | Before | After |
| --- | ---: | ---: |
| Size of a program with threads and no hook, median of 317 | | 36,896 bytes more |
| Reading 16 MB from a pipe, 64 bytes a call | 54.1 ms | 70.8 ms |
| Reading 256 MB from a pipe, 8,192 bytes a call | 159.9 ms | 160.9 ms |
| Printing 200,000 lines to a file | 104.6 ms | 105.8 ms |
| Printing the same to `/dev/null` | 59.8 ms | 62.9 ms |

Printing to a terminal costs about 0.2 µs more for each print, which is 19% in a program that does nothing else.

A program without threads makes the same calls as before, and its functions are the same.
