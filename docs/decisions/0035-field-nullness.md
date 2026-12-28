# 0035: Field, static and parameter nullness from one gathering run

- Status: adopted, with two variants declined
- Date: 2026-12-06

## Decision

The optimizer proves that some instance fields, static fields and parameters of static, private and constructor methods never hold null, and removes the null checks on reads of them. Facts are gathered in one optimizer run and frozen before inlining. Each fact rests on named premises (`FieldPremise`), and each premise has a check in the code and a mutation test that aborts when the check is switched off.

- Declined: a full extra gathering run, which would let facts chain.
- Declined for the default build: the extra run limited to functions that can gain. It is the first candidate for an opt-in higher optimization level.

## Evidence

- Against main `ec1fdc2`, reference machine, one session: compile instructions hello +0.42%, gateway +0.02%, exp4j −0.26%, nbody-1 +0.18%. On `8f00fa6` the budget run reads hello +0.4%, gateway −0.1%, exp4j −0.4%, nbody-1 0.0% against the entries, which were left as recorded.
- Run-time instructions are equal or lower on all ten benchmark programs: havlak −10.3%, ablation −8.8%, exp4j −5.6%. `.text` is 0.68% to 1.33% smaller. All outputs match.
- Null checks left after optimization on the ten programs: 5,386 to 3,795.
- The full extra run costs +2.77% on hello (gateway +2.60%, exp4j +1.69%, nbody-1 +3.69%) and would remove 861 more checks. The limited form costs +2.59% on hello: it skips 650 of 1,066 functions on the probe but saves only 8% to 14% of the extra run.
- Two outside reviews. The first found a may-alias set used as exact for a constructor's own stores; fixed with a must-alias set and the premise `ExactReceiver`. The second, a review of every premise with probe programs run against OpenJDK 25, found the analysis sound on everything `javac` emits and on class files the JVM's verifier accepts, and found two wrong facts on class files the verifier rejects: a `new C` object initialized through another class's `<init>`, now an `ObjectUsedBeforeConstructor` finding in the lifter, and a `super(...)` call whose exception is caught inside the constructor, now covered by the premise `NormalCompletion`.
- In test builds each removed check is replaced by a trap that names the fact. Both wrong facts above were caught by that trap before they were fixed.

## Given up

- Chained facts: a field written from a proven parameter, or a parameter passed on from a proven parameter, stays unproven. One run keeps 65% of what two runs remove overall, 44% to 48% on the five small programs.
- A wrong fact can go untrapped in a test build when every reader of the field or parameter is erased or inlined and the fact changes no output there. Source-side traps (argument checks at inlined calls, field checks at constructor exit) would close this, size S each, and are not built.
- Depends on record 0030: without deepest-first inlining the new facts made havlak 18.3% slower.
- The compiler has no bytecode verifier. The premises hold for every class file the lifter accepts, as far as two reviews could find; a class file the JVM would reject is still accepted where no premise needs it rejected.

## What would reopen it

- The extra run: a form measured at +2.0% or less on hello together with the gathering run, or an opt-in optimization level to hold it.
- Any change that lets an object be seen between `new` and the end of its constructor in a new way (a moving or concurrent collector, a second thread, reflection, deserialization, `Unsafe.allocateInstance`).
- A runtime function that writes a Java field: it must go through `write_field` and be listed in `RUNTIME_WRITTEN_FIELDS`.

## Amendment, 2026-12-06: source-side traps

The untrapped case under "Given up" is closed for parameters and instance fields. Trap builds now check an argument at an inlined call whose callee has a parameter fact, and a field with a fact at constructor exit, so a wrong fact aborts whatever the inliner decides. It was found the same day: an inliner change made the `NonnullArguments` mutation exit normally, because the only real call to the fixture's method had existed through a stranded-call defect.

- Release output is byte-identical on the four budget programs and compile instructions move by 0.00% to +0.05%.
- Escape analysis visits uses in program order only when the decision log is on. Sorting in every build cost 0.22% to 0.33%.
- Given up: the test that trap builds leave optimizer decisions unchanged no longer compares the two IRs as equal text. It accepts inserted fact-check lines and renames values by first appearance. Its decision-log and statistics comparisons stay exact.
- Not built: a check at `<clinit>` exit for static fields with facts.

## Amendment, 2026-12-28: what a constructor may do before a static store

A constructor, or the part of an initializer before the store, may also do the following (issue 1025):

- Concatenate primitives and strings, and construct a built-in exception with no argument or a message (premise `QuietCalls`).
- Read a static field other than the one being proven, where no class guard is needed (`NoClassStart`, `UnreadByConstructors`).
- Create objects whose constructors are inert, to 64 levels (`InertConstruction`).

Before this, `ArrayList()`, `HashMap()`, `LinkedHashMap()`, `HashSet()` and `LinkedHashSet()` left the static fields made from them unproven, and every static field stored after them. In the program of issue 1025, one call went from 40 allocated bytes to none, and 2,000,000 calls from 10.17 to 6.64 billion instructions.

Calls to static helpers in constructors are not covered, so the constructors of maps and sets that take a size, and `ArrayDeque`, stay unproven.
