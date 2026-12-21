# 0039: Type facts merge across joins, in functions that have a type check; the unguarded and block-argument-only variants are declined

- Status: adopted, variants declined
- Date: 2026-12-06

## Decision

The type-check pass keeps a proved type across a join when every incoming edge proves it, through block arguments and through local slots with several definitions. It runs only in functions that contain a cast, an `instanceof` or a checked reference array store. A fact that names `java/lang/Object` is not recorded: it says nothing, and a finding must not read "known only as Object".

Every removal is checked in test builds by the proof traps for casts, folded `instanceof` and array stores.

## Evidence

All counts are surviving `jrt` checks in the 164 compiling corpus programs; instructions are the release compiler's on the reference machine.

- Corpus, all code and user code: casts 9,349 to 7,543 and 982 to 823 (−16.2%); `instanceof` 3,224 to 3,191 and 342 to 309 (−9.6%); checked reference array stores 1,094 to 981 and 241 to 157 (−34.9%). Gateway casts 234 to 184, 42 to 26 in its own code.
- Compile instructions −0.62% to −1.12% against the main it was built on. With the cast traps it needed, the pair is −0.41% to −0.85% against the main before both.
- The function guard alone saves 0.56% to 0.88% with no change to the IR. The merge then costs +0.26% to +0.35% over the guard alone.
- Run time, 30 runs per program, outputs matching the JVM: no movement (gateway −0.6%, storage +0.4%, nbody 0.0%). The gain is checks removed, not time measured.
- Dropping `Object` facts loses no removal on any benchmark or corpus program, saves a further 0.04% to 0.10%, and removes 7 library casts to `Object`.

## Declined variants

- **The merge in every function.** +0.87% to +1.07% compile instructions on all four budget programs for identical IR and identical removals. Nothing is given up by guarding.
- **Block arguments only, without multi-definition slots.** It saves 0.10% to 0.15% against the adopted form and misses 30 of 156 user cast removals, 26 of 38 `instanceof` and 41 of 87 array stores, among them the stores after an inlined `Integer.valueOf`.

## Given up

- About 500 lines in `opt/type_check.rs`, and +0.26% to +0.35% of compile instructions over taking the guard alone, for removals with no measured run-time effect on the ten programs.

## What would reopen it

- A cast-heavy program on which the merge costs measurable compile time.
- Local promotion gaining full phi construction for locals with several definitions: the slot tracking here then becomes redundant, and the block-argument form is enough.
- A soundness defect in slot or block-argument merging.
