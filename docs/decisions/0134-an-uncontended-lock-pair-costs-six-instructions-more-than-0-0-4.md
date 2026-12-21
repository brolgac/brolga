# 0134: An uncontended lock pair costs six instructions more than on 0.0.4

- Status: adopted
- Date: 2026-12-14

## Decision

- `Thread` has no static initializer and its private constructor calls no method that can reach it again. The constructor installs `ThreadAccess.threads` behind a null test, and a new thread takes its inheritable values in `inheritLocals()`, which the public constructor, the builders and `startVirtualThread` call once the private constructor has returned.
- Every reader of `ThreadAccess.threads` holds a `Thread` before it reads the field. No reader tests it for null, so a broken rule is a `NullPointerException`.
- An uncontended `ReentrantLock` lock and unlock pair in a program with no threads costs 68 instructions. On 0.0.4 it cost 62. The six are accepted.
- Each release records `BenchLibrary` and `BenchInterfaceCall` on the release commit beside the last release's row (`docs/releases/RELEASING.md`), so a comparison is against the last release and not against a base that moves.

## Context

Issue 301. The 0.0.5 release measurements found the pair at 105 instructions, 68% slower than 0.0.4. Decision 0123 had measured library locking against its own parent commit, where the cost was already present, so it went unseen.

## Evidence

- Instructions per pair (`perf stat instructions:u`, `BenchLibrary lock 60000000`, the benchmark from `main` at every revision): 62.0 on `v0.0.4`; 98.0 from threads stage 3, whose `Thread.currentThread()` asked the runtime twice per pair; 104.0 after issue 198; 105.0 on `main` at b663924; 68.0 with this change.
- Where the 43 went. Issue 198 gave `Thread` a static initializer, which cost six class-initialization checks per pair, about 27 instructions: the pass that removes such checks runs before inlining (issue 307). It also made the private constructor, `currentThread()` and `main()` call one another. The inliner catches only a method that calls itself, so it copied the three into each other until `ReentrantLock.unlock` was 2,728 operations and could not be inlined, about 14 instructions (issue 306).
- The remaining six are spills and moves. The constructor's cold install path, inlined into the loop through `main()`, keeps more values alive across it. With the install removed, which is not a correct program, the count is 62.0.
- Time, one core, `hyperfine -N -w 3 -r 30`, outputs equal: the lock case runs in 143.5 ms on 0.0.4, 243.9 ms on `main` and 159.7 ms with this change. `BenchHooked` lock goes from 257.5 ms to 159.3 ms. Every other `BenchLibrary` case has an equal instruction count before and after.
- Compiling `BenchLibrary` takes 3.7 G instructions where it took 7.0 G. The compile budget's programs move by -1.4% to +0.8%.
- `ThreadLocalsSubclass` (a subclass constructor's body runs after `childValue`, and a `childValue` that throws leaves the constructor), `ThreadBlockerFirst` (`LockSupport.setCurrentBlocker` as a program's first use of `Thread`; it fails with the old read order) and `HookNeverRegistered` (hook code reachable, no hook registered), all compared with the JVM.
- `BenchInterfaceCall spread`, 16% slower than 0.0.4 in the same measurements with 17% fewer instructions, is code placement: moving the loop inside its 64-byte block moves 0.0.4 between 484 and 647 ms and `main` between 472 and 620 ms.

## What is given up

- Six instructions per uncontended pair against 0.0.4, about 11% on a loop that does nothing but lock and unlock.
- One load and one branch in each `Thread` construction.

## What would reopen it

- Issue 307 (a class-initialization check that arrives with an inlined body is removed when an earlier one dominates it) would allow a static initializer again and take the install out of the constructor.
- Issue 306 (the inliner bounds copying around a cycle of methods).
