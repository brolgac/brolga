# 0020: The collection threshold's floor stays at 1 MiB

- Status: dropped after measurement
- Date: 2026-12-05

## Decision

`INITIAL_GC_THRESHOLD` stays at 1 MiB. No other fixed floor is adopted, and the threshold gets no jitter or other nondeterminism.

## Context

A collection runs when live bytes would pass `max(2 × peak live, 1 MiB)`. The 8-byte header (0019) made Storage 13.9% slower without changing its collection count: its collections moved to moments with twice the live data. A fixed byte threshold and a periodic workload can lock into a bad phase, and a different floor looked like the cheap answer.

## Evidence

Four builds that differ only in the constant (1, 1.25, 1.5 and 2 MiB), one session on the reference build machine, 30 runs after 3 warm-ups, callgrind on all ten programs, collection counts from `collect_locked`. Changes are against 1 MiB.

| Program | Time at 1.25 | at 1.5 | at 2 | Instructions at 1.25 | at 1.5 | at 2 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| storage | −10.3% | −16.8% | −10.9% | −13.0% | −19.5% | −15.4% |
| havlak | +13.2% | +3.8% | +13.4% | +9.8% | +9.4% | +9.7% |
| early-peak | +1.9% | +25.3% | +24.6% | +5.1% | +2.3% | −0.6% |
| the other seven | within ±1.3% | | | | | |
| geomean | +0.3% | +0.8% | +2.5% | +0.1% | −1.1% | −1.0% |

- Storage's loss moves to Havlak. Havlak collects about as often at every floor (55, 49, 54, 48 times), but the collector's instructions rise from 286 M to about 408 M, because each collection lands with more live data.
- Peak resident memory rises with the floor on most programs (gateway 5.5 → 6.8 MB at 2 MiB).
- early-peak's time is bimodal at 1.5 and 2 MiB while its instructions stay flat. The cause was not found, and it does not change the outcome.

## Consequences

- Given up: Storage's 10 to 17%, which includes what it lost in 0019.
- The finding stands that collection cost on these programs depends on where in a program's cycle a collection lands, by 10% or more, and that a constant cannot fix that for every program at once. Benchmark comparisons of collector changes should report collector instructions and live bytes at collection beside wall time, so a phase shift is not mistaken for a layout cost.

## What would reopen it

- A threshold policy that does not rest on a fixed byte count, such as one driven by live data found at the last collection or by allocation rate, measured on the same ten programs.
- A program set where every phase-locked program sits on the same side of one floor.
- An explanation of early-peak's bimodal timing that depends on the floor.
