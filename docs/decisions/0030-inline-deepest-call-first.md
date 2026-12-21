# 0030: The inliner takes the deepest call first

- Status: adopted
- Date: 2026-12-06

## Decision

Each inlining step takes the inlinable call with the greatest loop depth, and among equals the first in block order. A caller with no loops is inlined exactly as before. The limits are unchanged: 400 operations and 16 inlines per caller per round, two rounds.

Loop depths come from natural loops, computed once per caller when it first has an inlinable call. Each inline gives the blocks it adds the call's depth plus their depth in the callee. Caller loops are never recomputed.

## Context

The budget used to go to calls in block order. Proving more receivers non-null (field nullness) made three cold `removeAll()` calls in Havlak's `findLoops` inlinable. They took the budget, three calls inside the hot loops were refused as too large, a lambda then escaped, and the program allocated once per iteration: 90.4 to 106.9 ms. Any later gain in what the optimizer proves could do the same.

## Evidence

Reference machine, 30 runs, outputs matching the JVM.

- Havlak with field nullness: 106.9 ms without this change, 82.7 ms with it, against main's 90.6.
- `AbstractMap.toString` on a 200,000-entry map: 589.9 to 571.9 ms (−3.1%), instructions −1.7%.
- Ten programs, this change alone: instructions equal or lower on eight; gateway +0.58%, exp4j +0.07%.
- Compile instructions: hello +2.7%, gateway +0.3%, exp4j +0.5%, nbody-1 +0.1%. The inliner's own work is +0.35% of hello's compile. The rest is three library methods compiled larger (`AbstractMap.toString` +3,328 bytes). `.text` +0.04% to +0.97%. The compile budget is re-recorded for this reason, under design principle 2's rule on trades in proportion.

## Declined with it

Depth order only when the operation limit binds, block order when only the count limit binds. It costs hello +0.2% instead of +2.6%. It gives up the 3.1% on `toString`, where the count limit binds, and part of Havlak's recovery (−7.9% against −8.7%). A hot call refused by the count limit is the same defect as one refused by the operation limit.

## Known defect, deferred

A callee's size is measured before its own calls are inlined. Taking a callee at the edge of the budget can strand that callee's calls, which it would have inlined if compiled alone. Gateway's `KeyedRoutes.keyFor` is the case: +5.7 M instructions. Block order avoided it there by accident. The fix (callers processed callee-first, or a site refused when the callee's own inlinable calls would not fit) is its own branch.

The limits themselves (45 operations and 8 blocks per callee, 400 per caller, 16 inlines) have no recorded derivation and have not been measured against the corpus.

## What would reopen it

- A program where a hot call is refused because deeper but rarer calls took the budget. Loop depth then gives way to an estimated frequency.
- Compile time on small programs becoming the binding constraint.

## Amendment, 2026-12-06: the budget-edge defect is fixed

The defect deferred above is fixed by refusing an inline at the budget edge when the callee's own inlinable calls, expanded and memoized, would not fit after it (`InlineBlocker::WouldStrandCalleeCalls`).

- Evidence, reference machine, base `3dc43ab`, 30 runs per program, outputs matching the JVM: gateway −0.98% instructions and −1.7% and −1.8% wall time in two runs, from the traced `KeyedRoutes.keyFor` case; the other nine programs within ±0.05% instructions; `.text` 0 to −12.6% (havlak −95 KB of setup code).
- Compile instructions with one codegen unit for the compiler: hello +0.16%, gateway −1.9%, exp4j −0.4%, nbody-1 −2.9%. The budget entries were left as recorded.
- Given up: when a callee is refused, the caller loses what inlining it would have shown in the next round, such as a non-null result. The report usually gives the next round's reason for the grown callee, which is true but does not name the first refusal.
- Not built: callee-first order. It needs callees charged at their size after their own inlining, which changes most inline decisions and is a new policy. It reopens with any work on the limits themselves, which still have no recorded derivation.
- Reopens if a program loses time because a hot callee is refused while the calls it would strand are cold: the refusal compares sizes and does not weigh how often a call runs.
- This change exposed a gap in the field-nullness traps, closed first by the source-side traps (record 0035, amended).

