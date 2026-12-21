# 0081: `SIGTERM`, `SIGINT` and `SIGHUP` stop the program as on the JVM, and shutdown hooks run one after another on the main thread

- Status: adopted
- Date: 2026-12-10

## Decision

A compiled program handles `SIGHUP`, `SIGINT` and `SIGTERM` and exits with 128 plus the signal's number, as the JVM does (issue 109). A signal ignored at startup stays ignored. `Runtime.addShutdownHook`, `removeShutdownHook` and `halt` exist.

- **The handler does only async-signal-safe work.** With no hook registered it calls `_exit`. Otherwise it stores the signal's number in one atomic and returns. It never runs Java and never touches the heap.
- **A program that cannot reach `addShutdownHook` has no polls and the old write path.** The compiler sees the whole program, so this is decided per program.
- **A program that can reach it polls the flag** at loop headers and in the prologue of every function that checks the stack. A read or write that must wait does so in `ppoll`. Hooks start only at those points, so never inside a collection or an allocation.
- **A loop proven finite and cheap carries no poll** (`shutdown/poll_sites.rs`): innermost, no call and no allocation, an `int` counter with a constant step and an invariant bound, and a body inside a cost budget. Operations that take tens of cycles are outside the budget, except that a loop's first division by a constant is priced as a multiply.
- **Hooks run one after another on the interrupted thread, in registration order.** A hook is a `Thread` object that never becomes a second thread (decision 0050). `System.exit` called by a hook blocks for good, which `Runtime.exit` documents.

## Evidence

- `docker stop` on a compiled program as PID 1: 10.07 s ending in `SIGKILL` on `main`, 0.05 s and exit 143 with hooks run on the branch. JVM probes gave the statuses 143, 130 and 129 and the behaviour of inherited dispositions, a second signal, and a signal during `System.exit`.
- No hook: instruction counts equal `main` to within thousands at startup; hello world is the same size.
- With a hook, against `main`, checksums equal: wall time at most +3% on the benchmarks, instructions up to +17% (BenchOrbit, 0% wall), `println` lines +8% to `/dev/null` and +2% to a pipe (about 50 ns per write for `pwritev2` over `write`), bulk writes equal.
- Polling every loop cost +23% on BenchAblation and +11% on a stream loop with a hook; the proof brought those to +0.5% and +0.2%.
- Signal to first hook: under 0.1 ms in a polled loop. In a proven loop of 2^32 iterations: 1.1 s empty, 24.2 s for the slowest body the budget admits (one remainder by a constant feeding an array load).
- A first-pass review traced the handler, every place the flag is observed, and the loop proof, and found neither an unsafe handler operation nor a wrongly accepted loop. Its four findings are fixed.

## What is given up

- **A long proven loop delays the hooks past `docker stop`'s ten seconds**: 24.2 s measured at worst in cache, and about 250 s by extrapolation for a body that misses the cache on every one of 2^32 iterations. Such a program is killed without its hooks.
- A runtime call in progress (a collection, an array copy) finishes before the signal is seen.
- The first constant division in a loop is priced below its cost on purpose, to keep a counted loop with one `% constant` free of a poll.
- With a hook, line-at-a-time output is 2% to 8% slower.
- Hooks do not run concurrently. A hook that never returns stops the later ones. A hook sees the state the interrupted thread left, including a half-finished `synchronized` block or class initializer, where the JVM's hook would wait for the lock.
- Under a sandbox that refuses `pwritev2`, a hooked program splits a socket write over 4,096 bytes, so one datagram becomes several (read from the code, not tested).

## What would reopen it

- A real program whose hooks are lost to a long proven loop: bound the trip count in the proof, or fold the prologue poll into the stack check (the handler poisons the stack limit), which also removes the per-call instructions.
- Real threads (decision 0050, issue 49): hooks become threads, and the differences above go away.

## Amendment, 2026-12-13: hooks in a program with threads (issue 198)

In a program that can start a thread, the hooks' task starts each hook's `Thread` as a task of its own, in registration order, and ends; the process ends when the last hook ends, even if a hook started a non-daemon thread. A hook's `System.exit` stops only that hook. The hand-over of the remaining hooks to a fresh task is gone, because every hook already has one. A program that cannot start a thread keeps this record's runner unchanged. Registration refuses a live thread (`Hook already running`), and a hook started before the shutdown does not run again, as probes `HookEdges` showed on the JVM.
