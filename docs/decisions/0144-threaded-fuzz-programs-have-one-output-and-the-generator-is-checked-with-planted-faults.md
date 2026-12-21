# 0144: Threaded fuzz programs have one output by construction, and planted faults check the generator

- Status: adopted
- Date: 2026-12-15

## Decision

The fuzzer has a second generator, `brolga-fuzz run --threads`, for programs with threads. It is separate from the single-threaded generator, whose programs and identity text do not change.

- Every generated program has one output on any schedule. Each unit guards each shared object by one discipline: a monitor, a lock, a hand-off through a queue or latch, a volatile or atomic, or a value fixed before the threads start. Nothing printed depends on completion order, timing, thread names, identity hashes or unordered iteration.
- The JVM runs each program five times, once pinned to one processor. Runs that disagree are a failure of that program and count against the run, so a generator fault cannot pass as clean.
- Shutdown hooks and signals stay out of the generator until issues 325 and 326 have landed and a later version adds them.
- The threaded share of the 0.1 fuzz bar is 25,000 programs of the 250,000, counted only on one generator version. A change to the generator raises `THREADS_VERSION` and restarts the threaded count.
- One chunk in ten of the counted run sets `JRT_GC_STRESS=1` on the compiled program. Threaded programs run on a 16 MB heap so collections happen while threads are parked.
- The generator's sensitivity is checked with planted faults kept as patches in `crates/brolga-fuzz/src/faults/`. A fault counts as found at the first failing seed, and must be found within three times its estimate. A miss is reported before the generator is changed, and the generator is then changed for the class of programs that was under-drawn, never toward the planted fault itself.
- The shrinker may not delete one statement of a pair whose result is only fixed as a pair.

## Why

Issue 268. The single-threaded fuzz bar says nothing about the scheduler, monitors, parking or the library's concurrent classes. A differential fuzzer needs programs whose output the JVM fixes, and a threaded program does not have that unless it is built to. A clean run of a generator that cannot see scheduler faults would be an empty claim, so the generator is measured against faults placed on purpose before its count starts.

## Evidence

- Ten planted faults, all found: nine in the scheduler, monitors, class initialization, collector roots and two library classes within 1 to 97 programs against bounds of 120 to 1,800, each failing with the optimizer on and off. The tenth, a load carried across a contended `monitorenter`, fails only with the optimizer on, at program 65, 188, 38 and 83 in four seed ranges, against a bound of 300.
- Two misses changed the generator, each reported first. Units that release waiters now run a drawn switch point before the release, because no program had two threads parked on one object. A family of units that read a field, cross a switch point and read it again was added, and its weight raised from 4 to 6, because reads across a switch were under-drawn.
- A release that finds two or more threads parked on one object happens in 24% of units (177 of 726), measured with a throwaway counter.
- A clean pilot of 1,000 programs had no failure, at 215 programs a minute on a loaded host. `JRT_GC_STRESS=1` costs 3%.
- Single mode: 400 emitted programs are byte-identical to the base commit's, and a folder made by either binary resumes under the other with no new program.
- An independent read of all fifteen unit kinds found no program with a second legal output. It found the shrinker pair fault, which a test now covers.

## What is given up

- The faults were written by the generator's author. They show sensitivity to the classes they model and not to every scheduler fault.
- A fault seen once in 100 to 360 programs is met dozens of times in 25,000. The three-times bound checks a pilot and is not the bar.
- The library classes that do not exist yet (`CyclicBarrier`, `Phaser`, `Exchanger`, `StampedLock`, `ScheduledExecutorService`, `ForkJoinPool`) are not generated.
- One output by construction is an argument and five agreeing JVM runs, not a proof.

## What would reopen this

- A program whose JVM runs disagree: the unit that made it is wrong.
- A scheduler or monitor defect found another way that the counted run passed: plant it, and report the miss.
- Hooks and signals becoming stable enough to generate.
