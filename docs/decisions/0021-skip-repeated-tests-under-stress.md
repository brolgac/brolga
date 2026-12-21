# 0021: Tests that repeat their plain run are not skipped under stress and ASan

- Status: dropped after measurement
- Date: 2026-12-05

## Decision

Every differential test runs in all three modes, including the 22 that execute no compiled code and the 4 that set stress mode themselves. No test returns early because of the mode it runs in.

## Context

`just verify` runs the differential binary three times: plain, under GC stress, and linked against AddressSanitizer. A trace showed 26 tests doing exactly the same work in more than one mode. Returning early from them in the repeating modes was the proposal.

## Evidence

Measured on a rented 32-core machine, suites only, warm, two interleaved rounds per configuration at `c180a43`:

| Configuration | Verify wall | CPU |
| --- | ---: | ---: |
| base | 143.5 s | |
| early returns | 138.9 s (−3.2%) | −4.3% |
| early returns and the core-dump limit | 136.5 s (−4.9%) | −3.0% |

- The early returns cut the stress part by about 9.6 s, but verify's wall time is set by the plain check part, which they do not touch.
- The claim "this test executes no compiled code" could not be checked cheaply. About 40 places in the tests start a program directly, on scoped threads and in child processes, so no single helper can enforce it. The sound form was a test hook in the runtime with one child process per declared test, which returns about a quarter of the saving and puts test-only code in the runtime.
- Left as a convention, a test later edited to run a program would silently lose its stress and ASan runs.

## Consequences

- Given up: about 3% of verify's wall time and 4% of its CPU.
- Kept from the same work: a 1-byte core-dump limit for the suites, which makes the kernel skip the crash handler when a test aborts a program on purpose (two tests fall from 50.7 s and 20.4 s to 7.0 s and 2.4 s of their own time).
- Verify time is now addressed by sharing compiled output between the three modes within one run.

## What would reopen it

A single choke point through which every test starts compiled code, so the claim can be asserted there for free.
