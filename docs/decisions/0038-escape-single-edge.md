# 0038: Escape analysis follows an edge into a block with one incoming edge; wall time on exp4j under 3% is not evidence alone

- Status: adopted
- Date: 2026-12-06

## Decision

An allocation passed as a block argument along a `br` or `cond_br` edge into a block with exactly one incoming edge is an alias, not an escape, and scalar replacement removes the argument. A block with two or more incoming edges is still a join and still an escape. After scalar replacement, local promotion runs only on the functions it changed.

A measurement rule comes with it. On exp4j a wall-time difference under about 3% is not evidence unless instructions changed or a layout control accompanies it.

## Evidence

- Before this, no allocation made in an inlined callee and returned from it could be removed: every inlined value-returning call ends in such a block. Found while measuring why no `Optional` in the gateway is removed (`docs/research/2026-12-06-optional-allocations.md`).
- Corpus, 164 programs: scalar-replaced sites 439 to 575, in 28 programs; the other 136 binaries are byte-identical. Gateway 4 to 10 sites, −0.6% instructions, 2.4% and 3.0% faster in the two run orders.
- Fixture `EscapeSingleEdge`: a one-return factory's allocation goes; two fresh objects joined, a fresh object joined with a shared static, and two returns keep theirs. A mutant that follows every edge fails it.
- Compile budget against `b73e115`: hello +0.24%, gateway −1.30%, exp4j +0.14%, nbody-1 +0.29%. Promoting every function after scalar replacement cost exp4j +1.2% compile instructions for byte-identical output on all 164 programs.
- exp4j measured 4.4% and 5.1% slower with identical instructions in its Java code. A control settled the cause, median ms forward and reversed, addresses checked with `nm`: main 50.5/50.6; the change padded back to main's exact addresses 50.9/50.9; main padded to the change's addresses 52.0/51.9; the change 52.8/53.1. Time follows the addresses. The change itself costs +0.7% there and main moved to the new layout costs +2.8%.
- A first control was void: its padding was an unreferenced function, which the link dropped. A heap-layout explanation was tested and rejected: 0 to 16 extra allocations before the benchmark changed nothing, and the padded build kept the higher simulated cache misses at main's speed.
- Adding one small class to exp4j moved main by 2%. Functions are already 64-byte aligned, so the sensitivity is position within a 4 KiB page and beyond, which more alignment does not fix.


### Amendment, 2026-12-07: decisions do not depend on use order

An outside review found that a reference comparison was judged when the walk reached it, against an alias set still being built. Visiting the comparison before the edge that makes its other operand an alias kept the allocation; the other order removed it. Output was the same either way, but a trap build and a release build could decide differently (`EscapeCompareTrapOrder`: 1 replacement against 0), and the logged analysis could report a decision the build did not make. Comparisons are now judged after the walk. Fixtures `EscapeCompareLogOrder` and `EscapeCompareTrapOrder` require the same replacements and the same decision log in both builds; the test fails on the earlier code. Corpus scalar-replaced sites 575 to 577, both in j2cl programs. The sort by program position stays when the log is on, because which escaping use is recorded still depends on order.

## Given up

- `java.switch` edges are not followed.
- The `Optional` cases in the gateway are unchanged: they meet the shared `empty()` at a real join.
- +0.7% on exp4j at identical addresses, unexplained.

## What would reopen it

- A measured allocation stopped at a switch edge.
- Another pass between the last inlining round and scalar replacement starting to create locals: then promoting only changed functions is no longer enough.
