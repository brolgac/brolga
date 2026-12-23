# 0179: Tests run even when their program did not change

- Status: dropped after measurement
- Date: 2026-12-23

## Decision

`just verify` runs every differential test each time. It keeps no record of earlier passes, and it skips no test because the test's program has the same bytes as in the last merge.

## Context

A full verify runs the same 791 differential tests three times: plain, with a collection on every allocation, and under AddressSanitizer. Issue 575 asked how much of that repeats a program that can't have changed since the last merge.

## Evidence

Everything was measured on 2026-12-23 on one build host with 32 threads, with the job alone on the machine. Each merge was built at the same paths, and the SHA-256 of every linked file and JIT module was recorded.

| Merges compared | Tests with nothing changed |
| --- | ---: |
| One merge built twice, as a control | 726 of 730 |
| A code generator change (issue 545) | 0 of 731 |
| A library change, the new `Scanner` (issue 497) | 1 of 718 |

- The library change reached nearly every program although most of them don't use `Scanner`. In the 30 pairs that were compared, all 4,650 changed functions differed only in constants. The ones that were looked at were type numbers, which move when a class is added.
- Running programs takes 29% of the tests' CPU time, or 42% with the JIT compiles that only serve a run.
- With nothing changed at all, skipping would save about 8.5 of 24 minutes. Without the tests that must always run, 2 to 3 minutes are left. Those tests can read a clock, files or the environment, or use threads or signals.
- Both real changes would have saved nothing.

## Consequences

Up to 3 minutes of a full verify are given up on a merge that leaves every program as it was. A merge of records only already runs the change tier and not the full verify (decision 0108).

In return no state passes from one verify to the next (decision 0024), and these errors stay visible:

- a test that depends on something its record would miss, such as an update of the C library;
- a test that passed by luck, such as one with a race.

## What would reopen it

- Most merges leave the linked programs unchanged. One step toward that is a type numbering that classes a program can't reach don't move.
- Running programs becomes most of the CPU time in all three parts.
- There is a way to prove that what a program reads from outside can't affect its result.
