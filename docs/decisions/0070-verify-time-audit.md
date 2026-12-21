# 0070: Verify-time audit: repeated JIT runs are skipped, GC stress stays on every merge

- Status: adopted
- Date: 2026-12-08

## Decision

`just verify` had grown from 438 s to about 750 s. An audit cut it to 463 s with these rules, which later tests follow:

- **A JIT run that repeats the plain run is skipped.** Under ASan and under `BROLGAC_TEST_BUILD`, the parity helper does not start the compiler's `--run` mode unless GC stress is on. The compiler binary runs programs on its own unsanitized runtime and reads neither setting, so that run was the plain run again.
- **Every fixture runs in full in the plain check and under the trusted-proof build.** Sweeps are thinned only under GC stress and ASan, and only where each step runs the same code paths.
- **The ASan regex battery uses the stress sample.** ASan instruments the runtime, not the compiled regex engine. Its 300 s limit, which decision 0054 mentions, no longer exists.
- **A slow library call is fixed in the library before a test is thinned.** `TimeZone.getAvailableIDs(int)` now reads raw offsets from the zone table and builds no rules.
- Miri runs both borrow models side by side in 8 shards each; the check part uses 12 test threads.
- **GC stress stays on every merge.** Running it by change type with a nightly full run was weighed and declined.

## Evidence

One run before and one after on the build host, warm build, nothing else on the lock; a few percent is noise.

| Part | Before | After |
| --- | ---: | ---: |
| Total | 748.4 s | 463.2 s |
| gc-stress | 748.3 s | 463.1 s |
| asan | 553.0 s | 422.2 s |
| check | 484.9 s | 419.8 s |
| miri | 542.0 s | 304.1 s |
| notrap | 330.3 s | 252.3 s |

- The fixture `UtilTimeZones` under stress on one core went from 228.6 s to 19.6 s with byte-identical output and nothing skipped.
- The only environment variable the three crates read besides `PATH` and `JAVA_HOME` is `JRT_GC_STRESS` (by grep), which is why the skipped JIT runs were repeats. `just build-configs` passes 286 of 286 in both configurations with the skip.
- Dropping the stress part would save at most 41 s (9%) after the audit, because ASan and check then set the wall time at about 420 s. The run uses about 28 of 32 threads throughout.
- The record holds four stress-only failures: two harness limits, one fixture's cost, one fixture's size. None was a compiler or runtime defect. Reports before the stack-map and collector work do not exist, so earlier ones would not appear. Stress does catch planted root and frame-walk bugs.

## What is given up

- The 6-minute target of AGENTS.md's old text is missed by 103 s. AGENTS.md no longer names a figure: principle 10 says the full run takes minutes on a many-core machine.
- Under ASan and the two build configurations the compiler's `--run` mode is exercised only by tests that set GC stress themselves.
- Under stress and ASan: the `Date` sweep steps by 100 instead of 20, the descriptor test runs 100 of 3,000 rounds, and the regex battery runs 2,055 of 28,838 patterns.

## What would reopen it

- The compiler binary gaining a setting that changes how `--run` compiles or which runtime it uses: the skipped JIT runs stop being repeats.
- Stress by change type: the stress part again exceeding the next part by a wide margin, or a faster host making wall time irrelevant.
- The next lever, caching or sharing the JIT compile (about 30% of the run's CPU), is tracked as an issue.
