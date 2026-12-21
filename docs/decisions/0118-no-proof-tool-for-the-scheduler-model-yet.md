# 0118: No proof tool for the scheduler model yet; an exhaustive small-scope test instead

- Status: declined
- Date: 2026-12-13

## Decision

Kani, Verus and TLA+ are not adopted for the cooperative scheduler and monitor model (`crates/brolga-rt/src/sched/`, issue 91). The model gets an exhaustive small-scope test in plain Rust instead (issue 247): every sequence of operations up to a stated bound in tasks, objects and depth, with the existing `check()` after each step.

This declines three tools for one target. It does not decline formal methods for the project. IR verification and the trapping proof checks stay, and issues 248 (the compiler proves which calls cannot switch tasks) and 217 (SMT-checked check elimination) are open.

Which kind of "never": use this instead. The replacement is the exhaustive test.

## Context

Reviews of cooperative threads stages 1 to 4 kept finding defects, and the owner asked whether a proof of the scheduler model would catch them earlier. The survey read each tool's documentation and release state on 2026-12-13 and ran none of them.

## Evidence

- The model is 1,763 lines with no `unsafe`, no raw pointers and no assembly. Its transitions take discrete arguments: which task, which object, which operation. Enumerating them up to a bound covers what a bounded model checker covers, on the code that ships.
- The model changed in five commits on 2026-12-11 and 12, and again for stage 4. A Verus proof is redone for every changed transition. A TLA+ spec is a second copy of the transitions, and nothing fails when it goes stale.
- Kani needs its own nightly toolchain beside the one Miri and AddressSanitizer use, and must compile all of `brolga-rt`, including the collector's assembly and the naked switch routines. `check()` and `Slab` use B-tree collections, which other projects report as very slow under its solver (minutes for one harness). None of this was measured here.
- Verus has no specification for `BinaryHeap` or `BTreeSet::pop_first`, which the model uses, and its library would become a dependency of the runtime, whose dependencies are limited to `libc` and `libm`.
- Three of the four invariants are checked after every step today. The fourth, that no notification is lost to an interrupt, is a property of a history, and every tool would need the same history the random walk already records.
- Most defects the reviews found lie outside the model: in generated code, collector roots and the library.

## What is given up

- An unbounded proof. The exhaustive test says nothing beyond its bound, and a defect that needs more tasks or more steps than the bound escapes it.
- A check that the model matches a written specification other than its own assertions.

## What would reopen it

- The model has stopped changing (after stage 5, issue 199) and a defect in it escaped the exhaustive test. The first step is then a time-boxed Kani trial on one invariant, with its run time in `just verify` measured.
- Verus gains the missing collection specifications and can check the model without becoming a runtime dependency.
