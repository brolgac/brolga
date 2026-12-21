# 0127: Loads are not kept across calls proven unable to switch

- Status: dropped after measurement
- Date: 2026-12-14

## Decision

In a program with threads, load elimination and loop hoisting keep treating every call as a possible task switch. The "cannot switch" fact (issue 248) is not used to keep field loads across calls. The fact stays, as a proof check under `--trap-proofs` and as the basis of two tests: one that checks the runtime's hand-kept list of entries that can switch, and one that lists the calls that can switch inside the library sections decisions 0124 and 0125 rely on.

## Context

Cooperative threads made every call a point where another thread may run, so no instance field is known across a call. The closed world can prove, per method, that no call it makes reaches a blocking point. Issue 248 proposed using that to win back the loads a program with threads lost.

## Evidence

The use was built: an invoke whose every target cannot switch was marked, the mark survived devirtualization and inlining, and load elimination treated a marked call as it does in a program with no threads. Measured alone, before and after, on one pinned core, with equal checksums.

| Program | Loads removed | Loads hoisted | Instructions run |
| --- | --- | --- | --- |
| A web gateway's logic on a virtual thread | 1631 to 1724 | 51 to 61 | -0.039% |
| `BenchLibraryThreads` (five rows) | 788 to 797 | 40 to 39 | each within 0.001% |

- Wall times (`hyperfine -N -w 3 -r 30`) moved inside their spread in both directions.
- Upper bound: a deliberately unsound build that called every call but a monitor entry quiet removed 1725 loads against 1724 on the gateway, and ran 0.040% fewer instructions. So no more precise fact, a narrower receiver for the `String.valueOf(Object)` callback included, can change the result.
- Best case: a loop written for it, 200,000,000 iterations, ran 1.1% fewer instructions.
- Compile cost of the use: 0.9% to 1.5% more instructions for the two programs with threads.

The loads a program with threads loses to cooperative mode are few and cold in these programs, because the hot loads sit in loops whose calls were inlined or already proven free of effects.

## Consequences

- Programs with threads pay about 1.5% of compile time less than they would have, and nothing at run time that was measured.
- The marking pass runs only in a `--trap-proofs` build of a program with threads.
- The measurement method and the patch are kept with the issue's reports, not in the tree.

## What would reopen it

- A program with threads whose profile shows repeated field loads across calls in a hot loop that inlining does not reach.
- Real OS threads (0.4 and 0.5), where the question changes: a field is then unknown across any point, not only across calls, and the fact that matters is which objects another thread can reach.
