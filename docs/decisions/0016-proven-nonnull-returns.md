# 0016: Non-null returns are proven; only natives are trusted

- Status: adopted
- Date: 2026-12-05

## Decision

A method with a Java body is treated as never returning null only when the compiler proves it: every return passes a value the null-check pass knows is non-null. The hand-written list holds only native methods, which have no body to prove, and a test fails the build if a listed method has one.

- Callees are proved before callers. Inside a cycle of calls, a call to a method not yet proven learns nothing, so no fact is assumed.
- A virtual call uses its target's fact only when the static owner and the resolved declarer are both classes and no subtype of the owner overrides the method. An interface call uses none until devirtualization turns it into a direct call.
- A local slot written on more than one path carries a non-null fact when every predecessor leaves it non-null. No slot fact crosses a loop's back edge.
- Under `--trap-proofs`, a proven method that returns null aborts, an inlined proven callee keeps a check at its return, and a listed native's result is checked.

## Context

The list trusted 30 methods on no proof, 18 of them with Java bodies, and one entry had already been found wrong. The owner asked for facts the compiler proves in place of facts it is told.

The old rule for virtual calls was unsound in two shapes: an interface as the static owner, and a method inherited as a default method. `main` never reached either, because no listed method had those shapes. Inference over user code would have.

## Evidence

- Of the 18 listed methods with bodies, 10 are proven. `Integer.valueOf` and `Long.valueOf` needed the slot rule.
- 8 are dropped because their proof needs a field to be non-null: `Optional.empty`, `ofNullable`, `filter`, `map`, `flatMap`, `Boolean.valueOf(boolean)`, `Enum.name`, `String.split(String, int)`. Trusting them again would remove 4 null checks on the nine programs and 12 on the 164-program corpus.
- Null checks left in final code: the nine programs 4,948 → 4,637 (−6.3%), the corpus 61,687 → 56,826 (−7.9%). Without the slot rule the nine keep 4,923, so the slot rule gives most of the gain.
- Run time, 30 runs pinned to one core, outputs matching the JVM: exp4j −7.2%, early-peak −13.5%, the rest within 1%.
- Compile instructions against `main` at `9d08a0a`: hello +0.81%, gateway +1.48%, exp4j +1.10%, nbody +2.18%. The proof's own call graph is about 0.1% of a compile per run of the pass; the rest is later passes acting on the new facts. The budget entry was re-recorded for that reason.
- The fixture `NonnullInference` holds both unsound shapes. With the old virtual-call rule restored, the build prints `null false` where the JVM prints `null true`.
- Reviewed by reading the pass, the nine verify parts on the merged tree, and 5,000 fuzzer seeds with proof traps on, 0 failing.

## Consequences

- A library method whose result ought to be non-null must be provable, or it loses the fact.
- Fields are not a source of facts.
- This closes one gap listed in 0007: a comparison with null that the optimizer folds on a non-null fact now leaves a check that aborts under `--trap-proofs`. Before, a wrong fact used only in a comparison printed a wrong answer and exited 0.
- Gaps in 0007 that remain: `checkcast` and `instanceof` removed on type facts; loads that load elimination replaces with a known value; class-initialization guards, checked at compile time only.

## What would reopen it

Field nullness: a field whose every write is provably non-null, with the argument about initialization order. It would prove `Optional.empty` and `Boolean.valueOf`, and through them the four `Optional` methods. It is also the first piece of build-time null safety, which is why it is planned and not because of the 16 checks.
