# Decision records

One file per decision that shapes the project, whether the answer was yes or no. A record exists so that nobody has to re-argue or re-measure a settled question, and so that a settled question can be reopened when its facts change.

## Rules

- Every idea, feature or prototype that is declined or dropped gets a record, in the same merge that records the outcome. `reports/` is not committed, so a report there is not the record.
- Adopted decisions get a record when they constrain later work: a format, an invariant, a dependency, a rule about what the project will not do.
- One author writes every record: the owner's orchestrating agent, or the owner. An implementer supplies the evidence in its report and does not write the record.
- A record states evidence. A decision made on reasoning alone says so.
- A record of a tradeoff between principles names the principles and says which won. A result that keeps repeating becomes a rule in `AGENTS.md`.
- Records are not edited to change their meaning. A new record supersedes an old one, and the old one's status line names it.
- `PROGRESS.md` links here where an outcome sets an invariant, a benchmark result or the direction. Open work is in the issue tracker (decision 0060).

## Format

```
# NNNN: Title

- Status: adopted | declined | dropped after measurement | dropped before building | superseded by NNNN
- Date: YYYY-MM-DD

## Decision
## Context
## Evidence
## Consequences
## What would reopen it
```

## Index

| No. | Decision | Status |
| --- | --- | --- |
| [0001](0001-teavm-class-library-base.md) | The class library starts from TeaVM's | Adopted |
| [0002](0002-no-openjdk-source.md) | No OpenJDK source in the repository or in front of library authors | Adopted |
| [0003](0003-closed-world-declines.md) | Features that break the closed world are not planned | Declined; superseded in part by 0154 |
| [0004](0004-own-regex-engine.md) | A hand-written regex engine, with a time box on parity | Adopted |
| [0005](0005-hashmap-iteration-order.md) | `HashMap` iterates in OpenJDK's order | Adopted |
| [0006](0006-own-collector-not-mmtk.md) | Our own collector, not MMTk | Declined (MMTk) |
| [0007](0007-proof-checks.md) | Every removed check can be turned back into a trap | Adopted |
| [0008](0008-compile-time-pure-initializers.md) | Evaluating pure class initializers at compile time | Dropped before building |
| [0009](0009-fxhash-compiler-maps.md) | Unseeded FxHash for the compiler's maps | Adopted |
| [0010](0010-collections-stay-in-java.md) | Collections are written in Java, not Rust | Declined (Rust) |
| [0011](0011-mark-region-prototype.md) | Mark-region allocation | Dropped after measurement |
| [0012](0012-slab-prefetch.md) | Prefetch on the slab free-list pop | Dropped after measurement |
| [0013](0013-slab-size-classes.md) | Finer slab size classes above 512 B | Dropped before building |
| [0014](0014-jtreg-unread-tests.md) | OpenJDK's tests run unread, behind a text scan and the container | Adopted |
| [0015](0015-slab-bump-allocation.md) | Bump allocation in fresh slabs | Dropped after measurement |
| [0016](0016-proven-nonnull-returns.md) | Non-null returns are proven; only natives are trusted | Adopted |
| [0017](0017-build-and-project-settings.md) | Build settings never change behaviour; project settings live in a file | Adopted |
| [0018](0018-teavm-stream-engine.md) | TeaVM's stream interfaces are imported; its stream engine is not | Adopted / declined after measurement |
| [0019](0019-eight-byte-slab-header.md) | An 8-byte object header | Adopted |
| [0020](0020-gc-threshold-floor.md) | A different floor for the collection threshold | Dropped after measurement |
| [0021](0021-skip-repeated-tests-under-stress.md) | Skipping tests that repeat their plain run under stress and ASan | Dropped after measurement |
| [0022](0022-lazy-arraylist-backing-array.md) | A lazy backing array for `ArrayList()` | Dropped after measurement |
| [0023](0023-lambda-singletons.md) | A lambda that captures nothing is one object per site | Adopted |
| [0024](0024-verify-compile-cache.md) | The three differential runs of one verify share compiled objects | Adopted |
| [0025](0025-lazy-sweep.md) | Lazy sweep | Dropped after measurement |
| [0026](0026-observable-thresholds-from-probes.md) | A size threshold a program can observe is taken from a probe | Adopted |
| [0027](0027-layouts-on-demand.md) | Class layouts and metadata are built for the classes a program uses | Adopted |
| [0028](0028-light-class-file-pass.md) | No light pass over unreached class files (reopened by 0058) | Declined |
| [0029](0029-strictmath-is-fdlibm.md) | `StrictMath` is a port of fdlibm; `Math` keeps its own results | Adopted |
| [0030](0030-inline-deepest-call-first.md) | The inliner takes the deepest call first | Adopted |
| [0031](0031-removed-method-entries.md) | Removed methods get short machine-code entries, encoded per architecture (amended for aarch64) | Adopted |
| [0032](0032-library-folder-key.md) | The library folder keys on content; a JDK behind a shim is not identified | Adopted |
| [0033](0033-collector-needs-no-rust-heap.md) | Throwing and collecting need nothing from the Rust heap | Adopted |
| [0034](0034-release-dependencies-one-codegen-unit.md) | Release builds compile dependencies as one codegen unit; the compiler crate keeps sixteen | Adopted, part declined |
| [0035](0035-field-nullness.md) | Field, static and parameter nullness from one gathering run | Adopted, variants declined |
| [0036](0036-teavm-bitset-declined.md) | TeaVM's `BitSet` is not imported | Declined |
| [0037](0037-default-target-cpu.md) | x86-64 binaries target x86-64-v2 by default; the build machine's CPU is an opt-in | Adopted |
| [0038](0038-escape-single-edge.md) | Escape analysis follows an edge into a block with one incoming edge; exp4j wall time under 3% is not evidence alone | Adopted |
| [0039](0039-type-facts-across-joins.md) | Type facts merge across joins in functions that have a type check | Adopted, variants declined |
| [0040](0040-scalar-replacement-through-joins-declined.md) | Scalar replacement through a real join is not built | Declined |
| [0041](0041-pass-skips.md) | Passes skip functions they cannot change and reuse dominator trees; four related savings are not built | Adopted, candidates not built |
| [0042](0042-java-28-after-25.md) | After Java 25, the next target is Java 28 | Adopted |
| [0043](0043-inlining-optional-calls-declined.md) | Inlining `Optional.filter` and `Optional.or` at their gateway call site: an extra null-check run, a higher block limit and a higher inline count | Declined |
| [0044](0044-verify-host-size.md) | The full verification run stays on a 32-core host; a 64-core host and higher thread counts measured | Declined |
| [0045](0045-exception-set-query.md) | `--check --throws` reports the exceptions that can escape a method; the runtime's throw table is checked in debug builds | Adopted |
| [0046](0046-preview-class-files-refused.md) | Class files compiled with `--enable-preview` are refused with a finding; no flag allows them | Adopted |
| [0047](0047-enum-labels-read-the-constant-table.md) | Enum labels in a pattern `switch` match through the constant table without the initialization guard, only for the enum shape `javac` writes | Adopted |
| [0048](0048-unthrown-exception-findings.md) | `--check-exceptions` reports declared checked exceptions never thrown and unreachable `catch` clauses, local and whole-program kept apart; library `throws` clauses must equal the JDK's | Adopted |
| [0049](0049-release-layout.md) | A release is one relocatable folder built by `just dist` with a prebuilt library; `java.version` and `Runtime.version()` are the JDK that built it; `just verify` gains a `dist` part | Adopted |
| [0050](0050-thread-local-holds-one-value.md) | `ThreadLocal` and `InheritableThreadLocal` hold one value while one thread runs Java code; a test fails as soon as a thread can start | Adopted |
| [0051](0051-java-time-from-threeten.md) | `java.time` is imported from TeaVM's copy of ThreeTen-Backport under its BSD-3-Clause and Apache-2.0 terms; zone rules and locale data refuse by name until their slices | Adopted |
| [0052](0052-scanner-written-here.md) | `java.util.Scanner` is written here from the API documentation and probes, because the pinned TeaVM has none; US English number forms only | Adopted |
| [0053](0053-synchronized-wrappers-written-here.md) | `Collections.synchronized*` return real locking wrappers written here, because TeaVM's return their argument; exclusion is untested until threads exist | Adopted |
| [0054](0054-test-programs-run-under-limits.md) | Compiled test programs run under a supervisor with time, memory and output limits, so a runaway fails one test instead of filling the machine | Adopted |
| [0055](0055-regalloc2-spill-fix-not-carried.md) | The open regalloc2 fix for in-loop spills (#272) is not carried: it gains 22% on `orbit` and costs 4.2% on `fannkuchredux`, and is unmerged | Declined |
| [0056](0056-zone-rules-from-the-build-jdk.md) | Region zone rules come from a table generated by running the build JDK's public API, read in the documented serialized form; the system's TZif files were measured and do not reproduce the JVM | Superseded by 0074 |
| [0057](0057-one-container-per-corpus-execution.md) | The corpus runner keeps one container per execution; sharing a container between a program's runs leaks `/tmp` and `/dev/shm` state and blurs result attribution | Declined |
| [0058](0058-library-index.md) | A library index written by `--build-stdlib`: a compile parses only the library classes it reaches; keyed to the compiler, each class file checked on read, no fallback | Adopted |
| [0059](0059-non-iso-calendars-pinned-allowance.md) | No more work on the non-ISO calendars; their known differences from the JVM are a pinned allowance named on the status page | Declined; amended by 0163 |
| [0060](0060-release-0-1-scope-and-issue-tracker.md) | The scope of the 0.1 release, and open work tracked as issues by milestone instead of in `PROGRESS.md` | Adopted; superseded in part by 0136 and 0153 |
| [0061](0061-time-providers-through-a-generated-hook.md) | Class path `java.time` providers reach the library through one generated hook class; the only library class the compiler replaces | Adopted; superseded in part by 0161 |
| [0062](0062-date-and-timezone-on-java-time.md) | `java.util.Date` and `TimeZone` written on `java.time`, not imported from TeaVM; one stored default zone; four pinned differences from the JVM | Adopted |
| [0063](0063-empty-dispatch-entries-throw.md) | An empty vtable or itable entry holds a stub that throws the JVM's linkage error; `new` of an abstract class throws; a gap the JDK's library could fill is a finding | Adopted |
| [0064](0064-atomics-and-concurrenthashmap-for-one-thread.md) | Atomics and `ConcurrentHashMap` as one-thread classes; the map iterates in insertion order and does not copy the JVM's order | Superseded by 0125 |
| [0065](0065-system-logger-over-java-util-logging.md) | `System.Logger` written here, forwarding to `java.util.logging`; caller found through a frame-table flag; not imported from TeaVM, whose logger is a console stub | Adopted |
| [0066](0066-calendar-on-the-date-arithmetic.md) | `Calendar` and `GregorianCalendar` written on `Date`'s arithmetic; week rules generated from the build JDK's public API; a pinned allowance and four unmatched JVM behaviours | Adopted |
| [0067](0067-simple-date-format-written-on-calendar.md) | `SimpleDateFormat` written on `Calendar` after TeaVM's parser failed nine documented behaviours; `DateFormat` and `DateFormatSymbols` imported; ROOT, `en` and `en-US` only | Adopted |
| [0068](0068-properties-order-not-matched.md) | `Properties` iteration order is not matched to the JVM's; the documentation leaves it open | Declined |
| [0069](0069-resource-bundles-found-at-build-time.md) | Resource bundles are found at build time from constant base names; a run-time name is a warning and finds embedded properties bundles only | Adopted |
| [0070](0070-verify-time-audit.md) | Verify-time audit: JIT runs that repeat the plain run are skipped, sweeps thin only under stress and ASan, GC stress stays on every merge | Adopted |
| [0071](0071-licence-mit-or-apache-2.md) | The project's own code is licensed `MIT OR Apache-2.0`; imported code and data keep their own terms | Adopted |
| [0072](0072-test-build-jit-compile-cache.md) | The test build caches `--run` compiles for one verify run, behind a test-only feature; Cranelift's per-function cache dropped | Adopted |
| [0073](0073-simple-formatter-zone-arguments-declined.md) | `SimpleFormatter` zone-dependent format arguments are not matched: the fix cost every logging program 28% in size and 78% in compile instructions | Declined |
| [0074](0074-data-tables-from-cldr-and-tzdata.md) | Library data tables are generated from pinned CLDR and tzdata archives, not through a JDK; JVM departures live in one capped file | Adopted |
| [0075](0075-user-spliterators-through-a-compiler-routed-hook.md) | A program's `spliterator()` override reaches `stream()` through a hook the compiler routes; bundled collections keep their direct path | Adopted |
| [0076](0076-offline-verify-and-light-online-checks.md) | `just verify` passes offline; `just online-checks` holds the light networked checks, with `cargo-deny` and its policy | Adopted |
| [0077](0077-jvm-failures-its-documentation-rules-out-are-not-copied.md) | A JVM failure that its own documentation rules out is not copied (`PropertyResourceBundle` truncated tail, `ByteArrayInputStream` wrapping span, fail-fast timing) | Declined |
| [0078](0078-five-jvm-behaviours-the-documentation-leaves-open-are-not-matched.md) | Five JVM behaviours that the documentation leaves open are not matched (`toMatchResult` after `usePattern`, `IdentityHashMap` stream entries, empty `addAll` on reversed views, pipeline `trySplit`, `toArray` over a mis-sized spliterator) | Declined |
| [0079](0079-equals-is-asked-of-the-argument-except-where-that-costs-speed.md) | Collections ask `argument.equals(element)` as the JVM does, except on five paths where copying its call pattern costs speed (`removeAll` on a size tie, `disjoint`, two `ConcurrentHashMap` view methods, `HashMap` entry `contains`), and `Properties` | Adopted |
| [0080](0080-stale-class-files-throw-where-proven-and-are-findings-otherwise.md) | A class file that contradicts the class path throws `IncompatibleClassChangeError` at the instruction where the JVM's answer is proven; unproven access and stale supertypes are findings | Adopted |
| [0081](0081-signals-stop-the-program-and-hooks-run-on-the-main-thread.md) | `SIGTERM`, `SIGINT` and `SIGHUP` stop the program with the JVM's status; shutdown hooks run one after another on the main thread; loops proven finite and cheap carry no signal poll | Adopted |
| [0082](0082-the-launcher-follows-the-jvm-where-it-differs-from-jls-12-1-4.md) | The program's `main` is chosen as the JDK 25 launcher chooses it (instance `main`, compact source files), also in three cases where the JVM differs from JLS 12.1.4 | Adopted |
| [0083](0083-a-build-writes-no-path-but-its-output.md) | A build writes no path but its output; the intermediate object is held in memory and handed to the linker through `/proc`, with no fallback to disk; amended for the link's output, which is staged and renamed into place | Adopted, amended |
| [0084](0084-a-failed-replace-keeps-the-target-unlike-the-jvm.md) | A failed `Files.copy` or `move` with `REPLACE_EXISTING` keeps the existing target, where the JVM loses it; superseded in part by 0146 for cross-device source changes, signal holds and recovery limits | Adopted; superseded in part |
| [0085](0085-module-provides-on-the-class-path-warn-and-do-not-load.md) | A module descriptor's `provides` on the class path gets a build warning for a loadable service no service file lists; it does not feed `ServiceLoader`, which would differ from `java -cp` | Adopted; loading declined |
| [0086](0086-zone-names-link-with-any-pattern-formatter-that-can-reach-a-region-zone.md) | `java.time` zone names are linked whenever a pattern formatter can reach a region zone, at 142 kB; pattern strings are not analysed | Adopted |
| [0087](0087-no-default-heap-limit.md) | A built program has no default heap limit; the JVM's quarter of physical memory is not copied, and `--max-heap` or `BROLGA_MAX_HEAP` sets one | Declined |
| [0088](0088-built-programs-are-stripped-and-a-runtime-panic-prints-no-backtrace.md) | Built programs are stripped by default (`--no-strip` keeps symbols); an executable's runtime panic prints its message and place and no backtrace, so both forms print the same | Adopted |
| [0089](0089-the-default-locale-follows-the-machine.md) | The default locale follows the environment as on the JVM; a call that needs locale data the library lacks throws, naming the locale, the variable and two ways out | Adopted |
| [0090](0090-one-os-thread-runs-java-code-through-0-1.md) | One OS thread runs all Java code through 0.1; virtual and platform threads are stacks the runtime switches between at blocking calls; real threads revisited before 1.0 | Adopted |
| [0091](0091-input-class-files-must-pass-jvm-verification.md) | The compiler accepts class files that pass JVM verification; for others it promises nothing, prefers a refusal (finding or panic), and builds no verifier | Adopted |
| [0092](0092-jni-is-not-planned-and-new-jdk-mechanisms-win.md) | JNI is not planned: native code is reached through the foreign function API. Where the JDK has replaced a mechanism, the replacement is the one supported (principle 12) | Adopted |
| [0093](0093-a-lambda-whose-interface-fails-to-initialize-throws-the-initializer-error.md) | A lambda whose interface fails to initialize throws `ExceptionInInitializerError`, then `NoClassDefFoundError`; the JVM's `InternalError` is not copied | Declined |
| [0094](0094-on-an-exactly-full-heap-implicit-exceptions-are-still-built.md) | On an exactly full heap, implicit exceptions are still built from a reserve where the JVM throws `OutOfMemoryError` | Adopted |
| [0095](0095-class-path-resources-are-embedded-by-constant-name.md) | Class path resources are embedded only when named by a string constant at a lookup; `getResource` waits for `java.net` | Adopted |
| [0096](0096-a-lock-call-only-another-thread-could-end-throws-an-error.md) | Superseded by 0124 |
| [0097](0097-gaussian-and-exponential-samplers-match-the-jvm-distribution-not-its-values.md) | `RandomGenerator.nextGaussian` and `nextExponential` match the JVM's distribution and not its values, by our own ziggurat written from the paper; matching bit for bit by measuring the JVM is declined. `SplittableRandom` follows the same rule | Adopted |
| [0098](0098-locale-codesets-beyond-four-are-read-as-utf-8.md) | A locale codeset other than ASCII, ISO-8859-1, ISO-8859-15 and UTF-8 is read as UTF-8; ISO-8859-15 was added for issue 177 at about 1% of compile time on the smallest program | Declined |
| [0099](0099-system-memory-refusals-throw-outofmemoryerror-with-three-listed-limits.md) | A refused system allocation throws `OutOfMemoryError` and many text operations use no Rust heap; start-up reservation, the string length limit and a refused failure record stay different from the JVM | Adopted |
| [0100](0100-verify-runs-the-corpus-with-proof-checks-on.md) | `just verify` runs the corpus with the optimizer's proof checks on, in one pass; erased class-initialization guards leave a check in a trap build | Adopted |
| [0101](0101-java-tool-options-is-read-below-the-compiled-settings-and-never-when-privileged.md) | `JAVA_TOOL_OPTIONS` is read as on the JVM, below the compiled limits and never by a privileged process; limit options in other spellings are refused by name | Adopted |
| [0102](0102-three-class-initialization-differences-are-declined.md) | Three class-initialization differences are declined: no `getStackTrace()` call when a failure is recorded, a lambda stays unusable after its interface fails, and the JVM's stray lead byte is not copied; `CLASS_INIT_CLINIT_FIRST` is adopted | Declined |
| [0103](0103-declared-class-names-come-from-innerclasses-and-are-kept-only-when-asked-for.md) | Declared class names come from `InnerClasses`, and a program carries them only when it calls `getSimpleName` or `getCanonicalName` | Adopted |
| [0104](0104-cast-and-instanceof-folds-do-not-trust-a-declared-interface-type.md) | Cast and `instanceof` folds need a bound from a check or from the verifier; a declared interface type gives none | Adopted |
| [0105](0105-the-file-tree-walker-is-written-here-not-imported-from-teavm.md) | `Files.walkFileTree` and `find` run on a walker written here, because TeaVM's ignores the link option and has no loop detection | Adopted |
| [0106](0106-what-holds-a-release.md) | Wrong answers or crashes on jointly compiled `javac` output, memory-safety defects and security defects hold a release. Other defects must be named in the notes. Reviews precede the release base. Only 0.0.6 may ship with issue 365's crash after address-space exhaustion and a caught `OutOfMemoryError`, and with the dropped locale extensions of issues 98 and 135 | Adopted |
| [0107](0107-a-call-argument-is-not-narrowed.md) | A narrow-typed call argument keeps the whole `int`, as on the JVM; narrowing happens at field, return and array stores only, and the optimizer may not assume a parameter's range from its type | Adopted |
| [0108](0108-a-merge-of-records-runs-the-change-tier.md) | A merge whose paths all need only the always-run parts runs the change tier, not the full verify; any other merge keeps the full run | Adopted |
| [0109](0109-final-sigma-follows-the-jvm-for-supplementary-code-points.md) | A capital sigma beside a supplementary code point is final exactly where the JVM makes it final, including a position effect that looks like a JVM defect; BMP code points keep the Unicode rule | Superseded by 0113 |
| [0110](0110-identity-hash-in-the-object-header.md) | An identity hash is a count stored in the 8-byte header on first request, not the address; a fixed-seed xorshift was measured and dropped; unseeded generators seed from the kernel; the allocator symbol carries the header version | Adopted |
| [0111](0111-class-files-newer-than-java-25-are-refused.md) | A class file newer than Java 25 is a finding that names the remedy, whether the program reaches the class or not; no override; copies under a multi-release jar's later versions and `module-info.class` are ignored as on the JVM | Adopted |
| [0112](0112-notices-for-built-programs.md) | A release carries one file with the notices a built program needs and `brolgac --notices` prints it; five licence calls confirmed (copyright line, no runtime exception, the JDK-derived rows, ThreeTen); a notice added for the CORE-MATH cube root that `libm`'s licence file omits | Adopted |
| [0113](0113-final-sigma-follows-unicode.md) | `toLowerCase` picks the final sigma by Unicode's Final_Sigma rule for every code point; the JVM still applies Unicode 4.0's rule (JDK-8133167), and that difference is one status row; matching the JVM wholly or in part was rejected | Adopted |
| [0114](0114-bootstrap-arguments-are-validated-or-the-build-is-refused.md) | Every `invokedynamic` site the frontend expands is checked against its holding class and call-site descriptor before code is emitted; a site that fails is a finding, so a few sites the JVM links and `javac` never writes are refused (issue 242) |
| [0115](0115-a-declared-interface-type-is-proved-or-checked-at-every-use.md) | Every `invokeinterface` and interface `invokespecial` carries a receiver check that only a checked fact removes, and IR verification rejects an unchecked devirtualized interface call; a non-implementer gets the JVM's error, at up to 0.35 ns on calls with an unproven receiver (issue 240) |
| [0116](0116-what-the-performance-gap-run-kept-and-dropped.md) | The performance-gap run (issue 229) kept direct copies, an inline `arraycopy`, leading-float concatenation and late inlining behind a null check; it dropped concatenation without the literal prefix, a `StringReader` countdown loop and a null-check-elimination follow-on, each with its measurement |
| [0117](0117-thread-local-holds-one-value-per-thread.md) | `ThreadLocal` keeps its values in an array on each `Thread`, with a cache that keeps a program without threads at its old speed; supersedes 0050 (issue 198) |
| [0118](0118-no-proof-tool-for-the-scheduler-model-yet.md) | Kani, Verus and TLA+ are declined for the scheduler model for now; an exhaustive small-scope test covers it (issues 91 and 247); reopens with a Kani trial once the model is stable |
| [0119](0119-message-format-links-date-formatting-only-for-patterns-that-may-need-it.md) | `MessageFormat` date and time elements link date formatting only when the pattern may need it; logging stays date-free and an explicit date element in a log message throws (issue 101) |
| [0120](0120-release-compilers-do-not-run-the-backend-ir-verifier.md) | A release compiler does not run the backend's IR verifier (18% to 21% fewer compile instructions); debug-assertion builds always do, and `--verify-codegen` turns it on for the fuzzer, corpus, `jtreg` and probe runs (issue 256); reopens on a released miscompile the verifier would have refused |
| [0121](0121-a-security-defect-in-a-release-is-fixed-forward-and-announced.md) | A security defect in a released version is fixed forward in a new release, announced by an advisory and a banner on each affected release; rated by kind of failure, not by a score; no recall and no backports before 1.0; building hostile input is safe, running it is not (issue 223); reopens at 1.0 or with a user who builds untrusted class files as a service |
| [0122](0122-history-is-published-as-it-is.md) | The repository goes public with its history as it is; no rewrite and no fresh repository; the tree is kept free of machine names and private addresses | Superseded by 0165 |
| [0123](0123-library-classes-lock-what-the-jvm-locks.md) | Classes documented as safe for several threads lock the monitors the JVM locks, checked by a generated lock map (issue 199) | Adopted |
| [0124](0124-locks-park-in-a-queue.md) | `java.util.concurrent.locks` park in a FIFO queue; documented guarantees hold, unspecified orders follow the scheduler; supersedes 0096 (issue 199) | Adopted |
| [0125](0125-concurrent-hash-map-and-atomics-hold-across-switches.md) | `ConcurrentHashMap` writes wait for another thread's computation and lookups retry after a change; atomics unchanged; supersedes 0064 (issue 199) | Adopted |
| [0126](0126-a-signal-waits-inside-a-print-to-the-standard-streams.md) | In a program with threads a signal during a call on `System.out` or `System.err` stops the thread as the call returns, or inside it when it waits for a reader; other library locks keep the hazard (issue 199) | Adopted |
| [0128](0128-the-mid-sized-program-is-snakeyaml-engine.md) | snakeyaml-engine replaces the private gateway in the compile budget, the Native Image comparison and the corpus; the budget is re-recorded on it (issue 272) | Adopted |
| [0127](0127-loads-are-not-kept-across-calls-that-cannot-switch.md) | Keeping field loads across calls proven unable to switch: 93 more loads removed, 0.04% fewer instructions, and an unsound upper bound finds one more (issue 248) | Dropped after measurement |
| [0129](0129-the-name-and-logo-are-not-under-the-code-licences.md) | The logo and the names "brolga" and "brolgac" are kept out of the code's licences; use to refer to the project is allowed | Adopted |
| [0130](0130-documented-guarantees-hold-under-signals-and-errors.md) | Principle 14: what the JDK documentation and the JLS guarantee holds while a signal is handled, during shutdown and after an error; the guarantee wins over stopping promptly | Adopted |
| [0131](0131-a-pool-never-shut-down-ends-with-the-deadlock-report.md) | Executors and futures are this library's own (TeaVM has none); a fixed or single pool never shut down ends with the deadlock report; callbacks run in the JVM's order; calls into program code leave pools and futures whole | Adopted |
| [0132](0132-an-interface-call-reads-a-fixed-slot.md) | An interface call loads its method from a fixed slot of the receiver's table, checked by an id compare, and scans only on a miss; tables hold holes | Adopted |
| [0133](0133-a-signal-never-stops-a-task-inside-library-code.md) | A program polls for a signal only in its own code, placed by frame after inlining; library code stops only at a wait; the runtime checks before an open that can wait for good; a hook that joins a stopped thread gets the deadlock report; 0126's no-stop regions are removed | Adopted |
| [0134](0134-an-uncontended-lock-pair-costs-six-instructions-more-than-0-0-4.md) | `Thread` has no static initializer and no constructor cycle, which takes an uncontended lock pair from 105 instructions to 68; the six over 0.0.4 are accepted; each release records the library benchmarks beside the last release's | Adopted |
| [0135](0135-at-a-signal-the-threads-keep-running-beside-the-hooks.md) | Decision 0090's choice 2 is reopened: a thread that sees a signal keeps running and the hooks run beside it; hook programs compile with real monitors; the poll becomes a verified switch; shutdown has its own scheduling rule; principle 14 covers signals, shutdown and errors, not plain library gaps | Adopted; stages 1 and 2 built |
| [0136](0136-the-0-1-scope-includes-threads-and-java-util-concurrent.md) | The demand report's 0.1 scope counts `java.util.concurrent`, `Thread`, `ThreadGroup` and the monitor methods, now that threads ship; sites that resolve read 98.9% where they read 99.0% | Adopted; superseded in part by 0153 |
| [0137](0137-properties-xml-follows-the-documentation-not-the-jdks-buffers.md) | `Properties` store and XML do what the documentation promises: entries copied under the monitor and written after, each entry set at its end tag, strict UTF-8; the JDK's buffer and block behaviour is not reproduced, and reviews do not ask for it | Adopted |
| [0138](0138-concurrent-linked-queue-and-deque-are-one-numbered-list.md) | `ConcurrentLinkedQueue` and `ConcurrentLinkedDeque` are our own over one list whose removed nodes keep only a number; `AbstractQueue` and `ReversedDeque` stop testing and then using; `trySplit` keeps a strict prefix where the JVM does not | 2^63 insertions at one end; real OS threads; a program relying on an undocumented self-call |
| [0139](0139-blocking-queues-hand-each-element-over.md) | The blocking queues are our own over one ring with element numbers; an element is handed to a waiter in the step that adds it, so waiters are served first come and never woken to retry; `drainTo` reserves nothing | A failed `drainTo` can lose what no longer fits; real OS threads; a program relying on a non-fair order |
| [0140](0140-concurrent-sorted-map-is-a-balanced-tree.md) | `ConcurrentSkipListMap` and `ConcurrentSkipListSet` are our own over a search tree balanced by node priorities, not a skip list; a search goes on after a comparison that changed the tree; a view removes after a test only if the value is still the one tested | Keys chosen from the fixed priority sequence make the tree a list; six listed differences from the JVM; 64 bytes a mapping | Keys from a network peer (sockets); real OS threads; a program relying on the JVM's `removeAll` outcome |
| [0141](0141-thread-pool-executor-is-the-pool-behind-executors.md) | `ThreadPoolExecutor` is our own and replaces the private pool behind `Executors`; an idle thread waits in the program's queue; a size is compared after the last call into the program; the pool takes tasks back by identity | Eight listed differences, four of them faults of the JVM fixed here; the queue's iterator must support `remove`; the deadlock report's idle frame is `parkFor` | Real OS threads; a program relying on a listed difference |
| [0142](0142-program-classes-may-not-name-the-internal-package.md) | A program class that refers to a class in `jdk/internal/brolga/` is a `ReservedPackageReference` finding in a check and in a build; `TestHooks` alone stays nameable for the task fixtures; a declared-only reference is refused too | Adopted |
| [0143](0143-brolgac-is-not-published-to-crates-io.md) | `brolgac` and its crates are not published to crates.io: `cargo install` cannot deliver the runtime and class library, and a published version cannot be withdrawn; install from the archive or with mise; reserving the names is the owner's call | Declined |
| [0144](0144-threaded-fuzz-programs-have-one-output-and-the-generator-is-checked-with-planted-faults.md) | The fuzzer's threaded generator builds programs with one output on any schedule and runs each five times on the JVM; 25,000 of the 250,000 are threaded, counted on one generator version; planted faults check its sensitivity, and a miss is reported before the generator changes | Adopted |
| [0145](0145-cooperative-threads-keep-explicit-switch-points.md) | Keep cooperative scheduling outside shutdown. Both loop polling strategies exceeded the run-time budget on some programs. | Dropped after measurement |
| [0146](0146-cross-device-moves-pin-the-source-and-name-recovery-paths.md) | A cross-device move pins its source after EXDEV, checks identity and names retained files after failure; handled signals wait through set-aside and recovery | Adopted |
| [0147](0147-regex-backtracking-does-not-poll-for-signals.md) | Decline a regex-engine signal poll after auditing matcher state, library callers and signal holds; a program-written `CharSequence` can provide a poll | Declined |
| [0148](0148-a-release-is-audited-as-a-whole.md) | For releases that change the runtime, compiler or library, reviewers read the runtime and compiler changes as a whole, plant about 20 faults to check the tests, and compare a sample of the library with the JVM | Adopted |
| [0149](0149-jit-code-on-x86-64-is-position-independent.md) | `--run` on x86-64 compiles position-independent code behind one checked module, at a cost of 52 to 112 kB of address space | Adopted |
| [0150](0150-the-kind-of-a-change-says-who-agrees-to-it.md) | Five kinds of change, each with its evidence and who agrees to it; new public surface, weakened checks, new dependencies and edits to the rule files wait for the owner; contributors read their own diff and summarize it briefly; a human reading of every change is not required | Adopted |
| [0151](0151-date-and-time-text-refuses-a-locale-script-the-build-has-no-data-for.md) | A locale whose script has no date row throws for each date and time item the build lacks; items whose every value matches the JVM keep working; zone names in such a locale always throw; other locales unchanged; amended for #385: an empty cell of a caller's zone table throws | Adopted |
| [0152](0152-legacy-zone-names-in-the-root-locale-are-refused.md) | With the root locale's stock symbols, a legacy parse of a zone name throws, `GMT` after a blank included; `GMT` and numeric offsets match the JVM; other locales unchanged | Adopted |
| [0153](0153-the-0-1-library-bar-names-what-it-leaves-out.md) | The 0.1 library bar leaves out named areas, each with a rule in the demand scope file: zip and jar, weak references, class metadata that is reflection, processes, `SecureRandom`, scheduled executors and fork/join among them; a rule can select members by the types their signatures name | Adopted; superseded in part by 0154 |
| [0154](0154-reflective-member-access-is-not-planned.md) | Reflective access to members (`Method.invoke`, `Field.get` and `set`, member and annotation lookups) is not planned, by a two-part test: the feature defeats the optimizer, and a build-time form exists. Queries a `Class` answers from type metadata stay supported. Replaces the reflection clause of 0003 | Adopted; superseded in part by 0156 |
| [0155](0155-unicode-locale-keys-without-data-are-refused.md) | `Locale` keeps its extensions; a service needing the Unicode key `rg`, `nu`, `ca`, `cu`, `tz` or `fw` without data for it throws, naming the locale; services the key does not change keep working | Adopted |
| [0156](0156-a-call-works-for-every-argument-or-is-not-supported.md) | Principle 15: a supported call works for every argument, and a constant only makes it faster or smaller. The atomic field updaters, `findVarHandle` and `ServiceLoader.load` are planned for any argument; `Class.forName` of a constant is not planned on its own. Changes part 1 of 0154's test | Adopted |
| [0157](0157-the-stack-trace-of-another-live-thread-is-empty.md) | `getStackTrace` on another live thread, and the entries for other threads in `getAllStackTraces`, are zero-length arrays, as the JDK documents for a VM without the information; #457 captures them | Adopted |
| [0159](0159-an-allowed-difference-names-the-sentence-that-allows-it.md) | Each difference from OpenJDK on the status page is a defect with an issue, unsupported with evidence, or allowed with a decision, a quoted documentation sentence and a program that shows it; thread ids, the source of a library method's log record and the blocker of a latch or semaphore waiter are settled as allowed | Adopted |
| [0158](0158-public-surface-is-checked-against-a-list-of-who-agreed-to-it.md) | Options, project keys, environment variables, JSON names and library members the JDK lacks are checked against a list that names who agreed to each; a pending one stops a release | Adopted |
| [0160](0160-probe-content-type-uses-the-host-table-and-a-short-list.md) | `Files.probeContentType` answers from `/etc/mime.types`, then from a list of 50 common extensions; OpenJDK's own list is longer | Adopted |
| [0161](0161-one-hook-class-serves-every-service-the-library-loads.md) | One hook class, `ClassPathProviders`, reaches the class path's providers of every service the library loads itself; file type detectors are the third | Adopted |
| [0162](0162-stacks-are-mapped-early-under-an-address-space-limit.md) | Under an address-space limit, `main`'s stack and the shutdown hooks' stacks are mapped early, so a full heap no longer turns a deep call into a crash; a stack that does not fit is refused at startup (issue 365) | Adopted |
| [0163](0163-the-hijrah-calendar-is-refused.md) | The Hijrah calendar printed a wrong date on 40% of days, so its classes are refused at build time and its names at run time; use a JVM | Declined |
| [0164](0164-a-build-always-starts-from-the-beginning.md) | No incremental build: the optimizer uses facts about the whole program, and full builds take seconds; looked at again when a real program takes more than 5 seconds with machine code generated on several cores (issue 490) | Declined |
| [0165](0165-the-public-repository-starts-with-one-commit.md) | The public repository is a new one that starts with one commit at 0.1; issues move to it and keep their numbers, with closed placeholders (amended 2026-12-21), and today's repository stays private as the archive (issue 464) | Adopted |
| [0166](0166-rmi-and-observable-are-not-planned.md) | `java.rmi` uses a JVM; deprecated `java.util.Observable` and `Observer` use a program-defined listener interface instead (issue 512) | Declined |
| [0167](0167-the-checksums-are-written-from-their-published-definitions.md) | `CRC32`, `Adler32` and `CRC32C` are written here from their RFCs, because TeaVM's only wrap JZlib; the two CRCs take 8 to 10 times as long as on the JVM (issue 398) | Adopted |
| [0168](0168-a-move-on-macos-keeps-the-source-when-its-resource-fork-does-not-arrive.md) | On macOS, `Files.move` to another volume fails and keeps the source when the resource fork can't be copied; the JVM deletes the source and loses the fork (issue 549) | Adopted |
| [0171](0171-cranelift-is-not-patched-to-keep-addresses-in-loops.md) | A function declares each data item once, so a loop holds one copy of its address; Cranelift is not patched to compute addresses again at each use, and moving code out of loops stays on (issue 545) | Declined |
| [0169](0169-a-field-holds-the-one-class-its-stores-create.md) | A field that only ever gets new objects of one class holds that class, which saves calls and type checks; the pending exception test, the frame pointer and moving constants out of loops stay (issue 513) | Adopted |
