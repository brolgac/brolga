# 0007: Every removed check can be turned back into a trap

- Status: adopted
- Date: 2026-12-05

## Decision

When the optimizer removes a check or replaces a dispatch on the strength of a proof, it leaves a mark. In `ProofChecks::Trap` (`--trap-proofs`) codegen turns each mark into a check that aborts, naming the place, if the proof was wrong. In `ProofChecks::Trust` a mark emits nothing. Tests and the fuzzer run with traps on.

## Context

Outside reviews found optimizer defects that every suite passed, because a wrong proof produced a wrong value and not a failure. Design principle 8 says a miscompile must not be able to hide.

## Evidence

- Covered: null, bounds and array-store checks; devirtualized calls (the receiver's table slot must hold the chosen method); every allocated class was counted as instantiated.
- Release objects with `Trust` are byte-identical to builds without the marks.
- Known gaps, 2026-12-05: a comparison folded to a constant on a non-null fact leaves no mark; erased class-initialization guards; `checkcast` and `instanceof` removed on type facts.

## Consequences

- A new optimization that removes a check adds its mark and a mutation test showing the trap fires.
- Test builds are slower than release builds.

## What would reopen it

Nothing foreseen. Gaps are closed, not accepted.

## Later records

- 0016 (2026-12-05) closed the gap for comparisons folded on a non-null fact, and added checks for proven and native non-null returns.
