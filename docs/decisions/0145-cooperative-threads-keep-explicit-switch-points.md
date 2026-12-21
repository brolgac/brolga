# 0145: Cooperative threads keep explicit switch points during normal execution

- Status: dropped after measurement
- Date: 2026-12-15

## Decision

Keep cooperative scheduling on one OS thread ([0090](0090-one-os-thread-runs-java-code-through-0-1.md), choice 3). The owner declined both proposals to let a timer interrupt a running loop and give another ready thread a turn (#328). Shutdown keeps its own scheduling rule ([0135](0135-at-a-signal-the-threads-keep-running-beside-the-hooks.md)).

## Context

A thread that spins until another thread sets a flag can keep the setter from ever running. Both prototypes used a 10 ms user CPU timer. Its handler set a flag. Compiled code checked the flag at a poll and could then switch tasks. The issue allowed a few percent of extra run time in programs with threads.

The first version polled every loop back-edge in program code and every program function entry. The narrower version skipped loops the compiler proved would end, kept entry polls only where library or synthesized code could call the function, and preserved registers across the cold call.

## Evidence

Both designs limit the cost of polling to programs with threads. In four programs without threads (hello, havlak, snakeyaml and nbody), enabling and disabling polling produced byte-identical binaries with optimization on and off. Both settings used the same prototype runtime, based on `3dc744d`. The comparison with `main` remains untested.

For timing, benchmarks that normally start no threads ran inside a newly started thread. Each version ran against its own baseline with polling disabled in the same session, pinned to one core. We compared median elapsed times over 30 runs after three warmups (`hyperfine -N -w 3 -r 30`, or the same counts in the container for third-party programs).

With optimization on, the narrower rule had a **median cost of +0.3% across 44 timed cases**. In 35 cases the slowdown was at most 3%, including cases that ran faster. Five exceeded 5%. The table includes all five and three cases where the narrower rule removed nearly all of the cost.

| Program | Every back-edge | Narrower rule |
| --- | ---: | ---: |
| `mon-recursive` | +15.4% | +14.6% |
| `ni-nbody` | +15.6% | +10.5% |
| `tl-workers` | +12.5% | +8.3% |
| `tight-scan` (synthetic) | +117.7% | +7.0% |
| `ni-fannkuchredux` | +13.5% | +5.3% |
| `ni-ablation` | +43.6% | +0.2% |
| `ni-orbit` and `ni-orbit-static`, each | +27.8% | 0.0% |

The first version also cost 7.0% to 27.4% across all six BenchInterfaceCall cases. With optimization off it cost 41.2% on ablation and 32.5% on fannkuchredux. The narrower rule cost 0.4% and 5.9% respectively in those runs.

Instruction counts corroborate the cost on ablation (+50.0% for every back-edge) and recursive monitors (+9.2% for the narrower rule). Counts used the median of three user-instruction measurements with perf, or one Callgrind run in the container. Outputs agreed across variants and with Java apart from the known random-gaussian difference (0097), also present in the baseline.

Both versions let the flag probes finish with optimization on and off. Neither helped a thread blocked in a read (#163) or a loop entirely in library code (#298 and #354). The narrower rule still lets a long loop with a proven end hold up other threads. It was measured on only one of the six interface cases and did not run the full differential suite. The register-preserving call was prototyped only on x86-64.

## Why the narrower rule was dropped

The low median still left several workloads over budget. Finishing the narrower version was a size L change, including an audit of every library section that calls back into program code. A timer could switch threads inside a callback while a library update was incomplete. With real OS threads planned for 0.4 and 0.5, the owner chose to defer preemption given those costs and the remaining work.

## Consequences

A spinning thread can still hang the program without a report. The Threads status row lists this limitation. Put `Thread.onSpinWait()` in the loop to let the setter run. That probe finished with polling disabled in both builds. Use a JVM when a program needs preemption and cannot yield.

Tests that rely on cooperative ordering, including `LatchSemaphoreThreads.latchHeadTimesOut`, can keep that assumption.

## What would reopen it

Revisit scheduling with real OS threads, if a program cannot add a yield and hangs in practice, or if a cheaper poll meets the run-time budget. If we revisit polling, start with the narrower rule. Extend the proof that a loop ends to `long` counters, check whether the exception handlers generated for `synchronized` can skip polling, and investigate why nbody slows down even when the compiler emits no machine code for the poll. Measure each change separately. Any new proposal for preemption needs the owner's agreement and evidence that library state stays consistent across switches.
