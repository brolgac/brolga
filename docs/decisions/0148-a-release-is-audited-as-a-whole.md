# 0148: A release is audited as a whole before the tag

- Status: adopted
- Date: 2026-12-16

## Decision

Every release that changes the compiler, the runtime or the library gets an audit of the combined changes since the last release tag. It comes on top of the review of each change and does not replace it. It has four parts.

1. **Signals, shutdown and threads.** A reviewer reads all the changes in this area together.
2. **Collector, allocation and compiler.** A reviewer reads all the changes together against the invariants in `PROGRESS.md`.
3. **Strength of the tests.** A reviewer plants about 20 faults, one at a time, in code that changed, and checks that a test fails for each.
4. **Library.** A reviewer compares a sample of the new and changed methods with the JVM, starting with those that have the least test evidence.

`docs/releases/RELEASING.md` has the procedure. Findings are sorted by decision 0106.

## Context

The owner asked on 2026-12-16 whether a release could be screened afterwards if an implementer or a reviewer had done poor work, and then made this audit standard practice.

The release tests run programs. They find wrong output, crashes and slowdowns in what those programs do. They do not show whether a test would notice a fault, and separate reviews can miss how changes interact.

## Evidence

- Issue 279, 2026-12-16. A reviewer spotted two ways a retry could split a datagram after a failed file type query. In candidate 3 a pending signal cancelled the write before it entered the kernel. In candidate 4 a timer interrupted the write before it sent any bytes. Separate probes fed each result into the retry loop. Both received three 4,096-byte messages instead of one 12,288-byte message. All 280 runtime tests had passed on candidate 3. The fuzzer does not generate these signal schedules.
- The reviewer also found by inspection that the cleanup test in candidate 4 would pass without the code that clears the timer request. The test never set a nonzero request.
- From `v0.0.5` to `494ead4`, `git diff --shortstat` counted 2,257 insertions in `crates/brolga-rt/src`, 1,208 in `crates/brolgac/src` and `crates/brolga-frontend/src` together, and 10,512 in `jstdlib` and `classlib/src` together. We can read the runtime and compiler changes in full and sample the library.

How many faults the tests catch has not been measured yet. The audit of 0.0.6 gives the first number.

## What is given up

A release waits for the audit and for tests that catch missed faults and for fixes required by decision 0106. A library method outside the sample gets no second look.

## What would reopen it

Two releases in a row where the audit finds nothing that needs a fix or a test. Then the parts that found nothing can shrink. A defect that reaches users in an audited area would widen that part.
