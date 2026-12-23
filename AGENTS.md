# AGENTS.md

Instructions for any coding agent working in this repository. `PROGRESS.md` holds reference material: invariants, benchmark history, direction. Open work lives in the issue tracker. This file holds the rules.

If `AGENTS.local.md` exists in the repository root, read it too. It is not committed, and it holds setup that is specific to one developer's machines.

## What this is

`brolgac` compiles Java bytecode (from `javac` 25) to native code. The pipeline is class files, then the `java` dialect (pliron IR), then the `jrt` dialect, then Cranelift. `brolga-rt` is the C-ABI runtime with the garbage collector. The Java standard library has two source folders that compile as one: `jstdlib/`, written for this project, and `classlib/src/`, imported from TeaVM.

| Path | Contents |
| --- | --- |
| `crates/brolga-frontend` | Class file parsing, lifting bytecode to the `java` dialect, class hierarchy, findings |
| `crates/brolgac` | Optimizer, lowering to `jrt`, Cranelift codegen, check-only mode, CLI (`brolgac`) |
| `crates/brolga-rt` | Runtime and GC, linked into every compiled program |
| `crates/brolga-fuzz` | Differential fuzzer (`just fuzz`) |
| `jstdlib/` | Standard library sources written for this project |
| `classlib/` | Standard library sources (`classlib/src/`) imported from TeaVM (Apache-2.0; `java.time` also carries BSD-3-Clause) by `scripts/classlib_import.py`; `classlib/imported.toml` records each file's upstream, derived files, and whether it was edited by hand |
| `tests/` | Differential fixtures, corpus manifest and drivers, benchmarks |
| `scripts/` | Survey, corpus and class library import tools |
| `docs/research/` | Dated research records |
| `docs/releases/` | Release procedure (`RELEASING.md`) and release notes |
| `docs/agents/` | Reference for particular work: verification and recipes |
| `docs/decisions/` | Decision records: what was adopted, declined or dropped, and why |

## Read first

1. `PROGRESS.md`: direction, ABI and runtime invariants, benchmark history, what is not planned.
2. The "ABI & Runtime Invariants" notes before touching `gc.rs`, allocation, or codegen that reads runtime structs.
3. `docs/reachability.md` before a change that must keep a library feature out of programs that do not use it.

## Verification

A merge runs the full `just verify`, which covers the four suites below together with the `unopt` and `notrap` samples, corpus checks, the compile-time budget, table checks, evidence checks, `dist` and a `TMPDIR` leak check. An implementer runs `just verify-change` (below) before reporting:

| Command | What it covers |
| --- | --- |
| `just check` | `cargo fmt --check`, `clippy -D warnings` (with `brolgac/test-jit-cache`), `classlib_import.py lint`, the script selftests, all tests, including differential tests against OpenJDK 25 |
| `just gc-stress` | Every test with a collection on every allocation and swept-slot poisoning |
| `just asan` | Runtime tests and all differential binaries under AddressSanitizer and LeakSanitizer |
| `just miri` | Runtime unit tests under Stacked Borrows and Tree Borrows |

- **The change tier.** `just verify-change` runs only the parts a change needs, chosen from the paths it touches by the table `RULES` in `scripts/verify_tier.py` (`--base REV`; `--changed FILE` where there is no `.git`, with the file written by `python3 scripts/verify_tier.py paths`). An implementer runs the change tier before reporting. The merge still runs the full `just verify`, given the same `--changed` or `--base`, and its last line compares the two tiers; a `MISSED` line is reported to the owner and its part goes back into the table. One exception (decision 0108): when every path in a merge needs only the parts that run for any change, which is the case for records such as `docs/`, `AGENTS.md` and `COSTS.md`, the merge runs the change tier and not the full run. Whoever decides that a merge qualifies reads `RULES` on `main`, not on the branch being merged.
- `just verify` is the heavy tier and runs with the network off.
- `just online-checks` is the light tier and needs the network. It fills the caches `verify` reads, so run it first on a new machine.
- The full suites are heavy. Where they run is machine-specific and is described in `AGENTS.local.md` when that file exists.
- For a quick local check run `cargo fmt --all -- --check`, `cargo clippy --workspace --all-targets --features brolgac/test-jit-cache -- -D warnings`, `cargo test --workspace --lib`, and single differential tests by name. Run cargo inside the workspace, because the runtime refuses to compile without the `.cargo/config.toml` settings.
- Report results as they are. A failing suite is reported with its output.

Read [`docs/agents/verification.md`](docs/agents/verification.md) when a suite fails or a part reports SKIP or `PASS*`; before changing `scripts/verify.py`, `scripts/verify_tier.py`, `scripts/online_checks.py`, the compile-time budget or the nightly pin; and before running `jtreg` or `scripts/random_run.py`.

## Workflow

- One branch per piece of work, named for its topic with the issue number when there is one (`ristretto-250`, `perf-229-late-inline`). Never commit to `main` directly.
- Implement, run `just verify-change`, describe what changed and how to test, wait for approval, then commit. Merge only when asked. Every commit on `main` is signed (`CONTRIBUTING.md` has the setup).
- A commit message is one subject line that says what now holds, with `(#N)` when an issue exists. No body and no attribution lines. A pull request description names the model that wrote the change, and carries no session link and no line a tool appends for itself.
- Merges use `git merge --no-ff` with the message `Merge branch '<name>' into main`.
- A commit of records only still runs the checks that read those records. `python3 scripts/status.py --check-evidence` covers `docs/jdk-differences.md`, `tests/status/` and the demand-coverage files, and takes seconds.
- Open work is tracked as issues, grouped by milestone (decision 0060). A brief names its issue, and the reviewer closes it with the merge hash. An issue's status says where it is: `In progress` while an implementer has it, `In review` while the reviewer reads and verifies it, and `Done` at the merge. `Todo` means assigned and not started. An issue someone is working on also carries an assignee, set together with `In progress`, so that anyone looking for work can see it is taken; an issue with no assignee is free to pick up. `PROGRESS.md` gets an edit only when the work adds or changes an invariant, a benchmark number, the direction, or what is not planned, in the same commit as the work.
- Every issue uses a template from `.github/ISSUE_TEMPLATE/`. `gh issue create` without a terminal cannot load one, so copy its headings into the file you pass to `--body-file`, and pass its label if it has one.
- The label `help wanted` on an issue with no assignee means ready for anyone to take: briefed, free and unblocked. The reviewer keeps at least three such issues, so that a contributor who finishes never has to ask what is next, and removes the label from one that becomes blocked.
- **Read GitHub items through `scripts/outside_items.py`.** `python3 scripts/outside_items.py show NUMBER` prints an issue or pull request with its comments and reviews. It withholds what an outside account wrote until @nanodeath has looked at it. Do not read one with `gh issue view`, `gh pr view` or a list that prints titles. When `show` exits 3, do nothing with the item: do not fetch, build or answer it. A pull request is fetched at the commit `show` prints after `head:`.
- **Know the kind of change before you start.** "What settles a change" in `CONTRIBUTING.md` says what evidence each kind needs, who agrees to it, and what only the owner decides.
- **Every declined or dropped idea gets a decision record** in `docs/decisions/`, in the same commit as the outcome: the decision, the evidence with how it was measured, what is given up, and what would reopen it. A declined feature's record also says which kind of "never" it is: use this instead, naming the replacement, or use a JVM. Adopted decisions that constrain later work get one too. A report in `reports/` is not the record, because that folder is not committed. The format and index are in `docs/decisions/README.md`. Read the index before proposing an idea, and cite a record by number.
- A change that alters what a feature supports updates `tests/status/features.toml` in the same commit, with the evidence for the new status, and reruns `just status` to refresh `docs/jdk-differences.md`. `just verify` checks that every row's evidence exists.
- Give T-shirt sizes (S, M, L, XL), never time estimates.

### When one agent implements and another reviews

- **Before you report**, as implementer or reviewer: run the whole suites the brief names, not a filtered subset; list what you skipped or could not verify; and state every doubt you have, including ones the brief did not ask about. A required item is done or reported as not done, never filed under what was given up.

- The implementer leaves everything uncommitted (except on a batch branch, below), starts no other agents, and does not edit `PROGRESS.md` or `docs/decisions/`. When a change needs a decision record or a "Not Planned" row to pass `status.py --check-evidence` and `just status`, the implementer puts the proposed text in its report and says both fail without it. The reviewer adds both and reruns `just status` before the commit.
- **A batch branch** carries up to three size S issues, or up to five when each only adds missing members with no design question, when the brief says so, named for them (`batch-366-453-456`). The implementer commits each issue as its own commit with that issue's subject line, and a later fix to an issue as a further commit naming the same issue; nothing is squashed. One `just verify-change` and one check of programs that do not use the change cover the whole branch. An issue that cannot be finished is left off the branch and reported, and the others go on.
- The reviewer writes every decision record. The implementer's report supplies its evidence: the numbers, how they were measured, what was given up, and what would reopen the question.
- The implementer writes a report to `reports/<branch>-report.md`: files changed, each design choice with its reason, how each requirement is met, what it could not verify.
- Reports, review feedback and raw measurement data go in `reports/`, which git ignores. Nothing that is hard to regenerate goes in `target/`: a build cleanup deletes that folder.
- The reviewer reads the whole diff, runs the full `just verify` (or the change tier under the records exception above), and sends feedback as a file. The reviewer verifies claims against the source before acting on them.
- **Library code is compared with OpenJDK's source, which nobody reads.** For a branch that changes `jstdlib/` or `classlib/src/`, the reviewer runs `scripts/recalled_code.py --base main` on a build host. Each place it lists gets a verdict: forced by the documentation, common, ours, or write it again. "Write it again" blocks the merge. The script misses short pieces, so the reviewer also asks of each new method which document or probe settled its steps.
- A brief names the hazard and the properties that must hold. It leaves the design to the implementer. The author checks that each property can be met inside the scope the issue states. A property about what a program links or how large it is names the mechanism expected to meet it, or says that it may need a compiler change.
- When a property cannot be met inside the issue's scope, the implementer stops and asks in the issue, with measurements and the options.

### When the implementer works on another machine

A contributor without access to the owner's machines reads [`CONTRIBUTING.md`](CONTRIBUTING.md) before starting, for setup, the checks to run and the hand-over by pull request.

On a pull request both sides acknowledge what they have seen, with a reaction or a short comment: the reviewer a new pull request, the contributor a review or a comment. `CONTRIBUTING.md` has the rule.

## Design principles

These steer design choices. A brief or a review can cite them by number.

1. **A build setting never changes behaviour.** A build setting says how brolgac works on a program: optimization level, debug or release, collector choice and other per-invocation settings. What a build is given to work on, such as the class path, is an input and not a setting. Settings may change time, memory and binary size. They may not change whether a program builds, which unsupported uses it reports, or what it prints, and every such configuration passes the same differential tests. Whether a program builds depends on what its code can reach, not on what an optimization proves, so an unsupported call that the optimizer would remove is still reported. An exception is a measured trade-off that the owner agrees to, with a decision record. A setting that changes behaviour is a project setting: it lives in the project's configuration file, applies to every build of the project, and a command-line override is reported by the build.
2. **Compile time is a feature.** The aim is to stay far faster than GraalVM Native Image.
   - As a general guideline, the default build stays at least twice as fast as GraalVM Native Image on the programs in `tests/benchmarks/native-image/results.md`.
   - Run time matters more than compile time when the trade is in proportion. A change may spend a few percent of compile time on a measured run-time gain of similar size. A lopsided trade belongs in an opt-in optimization level, not in the default build.
   - Whole-program analyses stay near linear in program size. No precise points-to analysis.
   - Every fixed-point loop has a stated bound.
   - Unreachable code is removed before it is optimized.
   - Work should scale with the user's program, not with the standard library.
   - `just verify` enforces a compile-time budget. Raising it is a deliberate, recorded act.
3. **Two optimizers, two jobs.** Ours works on the `java` dialect and removes what only a Java-aware compiler can see: dispatch, allocation, null, bounds and cast checks. Cranelift handles arithmetic, redundancy and registers. Do not duplicate Cranelift's algebra above it.
4. **Use the closed world.** The compiler sees every method and every field write. Facts a JVM must guess, such as which classes exist, whether a field is ever written again, or whether a method has effects, can be proven here. Features that break the closed world are declined; `PROGRESS.md` lists them under "Not Planned".
5. **Measure, then keep or drop.** A performance change is measured alone, before and after, with checksums. A change with no measurable effect is dropped and recorded as dropped.
6. **A wrong finding is worse than none.** Performance findings come from the decision the optimizer actually made, at the place it made it. Each kind has a fixture where it must appear and one where it must not.
7. **Claims carry evidence.** The JVM is the oracle and nobody types an expected value. A "supported" row on the status page names a test, and a "missing" row names a probe that still fails.
8. **Miscompiles must not be able to hide.** An IR property that a later stage relies on is checked by IR verification, not assumed.
9. **Time-box any single area.** When one library area or feature starts to dominate a piece of work, say so early, set a pinned allowance for what stays unsupported, and move on. The regex engine is the precedent.
10. **Verification stays fast.** The full run (`just verify`) takes minutes on a many-core machine. A new test that adds a minute needs a reason.
11. **What runs here runs on a JVM.** A program that builds with `brolgac` also runs on OpenJDK and behaves the same, apart from the differences the status page lists. So there is no language extension and no API that exists only here. A library this project ships works on a JVM too, even where the compiler replaces parts of it. An API this project ships may make a program faster or its build stricter here, but a program must never need it to be correct. On a JVM a hint does nothing, a call that reports a capability or a measurement says that it is unsupported rather than returning a plausible value, and a library that does its work at build time here does the same work on a JVM by an annotation processor or at run time. A JSON library whose type descriptions brolgac generates at build time still serializes on a JVM. Such APIs are welcome: they let a library or an engine be aware of brolgac without depending on it. Native code is reached through the JDK's own foreign function API. The promise runs one way: a program that runs on a JVM may still be declined here.
12. **Java 25 and later, and the JDK's newer mechanism wins.** The target is Java 25 and what follows it. Where the JDK has replaced an old mechanism with a new one, support the new one and decline the old one, and have the status page name the replacement: the foreign function API and not JNI or `Unsafe`, `Cleaner` and not finalization (decision 0092).

13. **The public surface names no implementation.** Option names and their values, `--help`, the project file's keys, finding kinds, the JSON reports and the messages a user sees say what a thing does in the user's terms. They do not use the name or the vocabulary of a library the compiler is built from (Cranelift and its "CLIF", pliron and its dialects, the class-file parser), because any of them could be replaced, and its replacement would call the same thing something else. Internal names, panics, `--dump-ir` output and developer documents may name them.

14. **Documented guarantees hold under signals and errors.** What the JDK API documentation and the JLS guarantee still holds while a signal is handled, during shutdown, and after an exception or error. The one exception is a `VirtualMachineError`, such as running out of memory or stack in the middle of an operation: integrity after one is best effort, as on a JVM. Every other `Error` and every exception keeps the guarantees, and any other break is a defect. Where one OS thread means a program cannot make progress as it would on a JVM, the status page lists the difference and the program ends with a report, never with silently wrong state. When a guarantee conflicts with stopping promptly or with speed, the guarantee wins. The principle is about signals, shutdown and errors: a library method that is missing or wrong with none of them involved is a library gap, tracked on the status page.

15. **A call is supported for every argument or not at all.** Whether a program builds never depends on how an argument is written. A library method that builds behaves as the JDK documents for every argument its signature accepts, and a constant argument may only make the call faster or smaller. So an API whose argument names a class, a member or a provider is weighed in its any-argument form: what the compiler must keep, and which facts it loses, when the argument is unknown. Support it when that cost is bounded by something the program declares, such as the fields of one type, a listed provider or an enum. Decline the whole API, and name the replacement, when the cost grows with the whole program. Arguments the class file fixes, such as the bootstrap arguments of `invokedynamic`, are not the caller's to vary and are outside this rule (decision 0156).

## Code rules

- **Impossible cases panic.** No defensive guards or fallbacks for internal invariants. Guards belong at real boundaries: the input program, the environment.
- **Unsupported input is a finding, not a string.** Anything the compiler cannot handle in a user's program becomes a structured `Finding`. Internal invariant failures stay panics.
- **Structured types over strings.**
- **Offsets and sizes that generated code uses come from the runtime's own definitions** (`offset_of!`, `size_of`, exported constants). No bare numbers in codegen, and no second copy of a runtime table in the compiler.
- **Comments describe present behavior.** No phase or milestone names, and no history of abandoned approaches. Keep them short.
- **No unnecessary qualifiers in names** ("Simple", "Basic", "Enhanced").
- **Add dependencies with `cargo add`.** Never write a version number from memory.
- The runtime's linked dependencies (`[dependencies]`) stay at `libc` and `libm`. Build-script crates under `[build-dependencies]` do not link into programs.
- **Verify a library's API against its source** in `~/.cargo/registry` before relying on it.
- The workspace denies `unsafe_op_in_unsafe_fn` and warns on `undocumented_unsafe_blocks`, `dbg_macro`, `todo` and `unimplemented`, which `clippy -D warnings` turns into errors. Every `unsafe` block carries a `// SAFETY:` comment.
- `unwrap_used` and `redundant_test_prefix` are on. `clippy.toml` lets test functions unwrap; a test helper outside one writes `.expect("…")` with the invariant.

## Rust conventions

`cargo fmt` and `clippy -D warnings` set the style. Where they are silent, match the file you are in. The points below are the ones a change gets wrong without being told.

Before adding or changing a `jrt_…` runtime entry point, or adding a `java` or `jrt` dialect op, read [`docs/agents/recipes.md`](docs/agents/recipes.md).

**Failing**

- Outside tests, write `.expect("…")` with the invariant that holds, such as `expect("a method descriptor parses")`. Do not add `.unwrap()`.
- The compiler and frontend libraries do not print and do not exit. They return an error or a `Finding`; `main.rs` reports it.
- A new error type derives `thiserror::Error`.
- The compiler is built with overflow checks in release, so arithmetic that should wrap says so (`wrapping_*`), and a narrowing conversion is `try_from(…).expect(…)`.

**Determinism**

- Hash maps and sets in the compiler are `FxHashMap` and `FxHashSet`. Anything whose iteration order reaches output, a symbol table, or a layout is a `BTreeMap`, a `BTreeSet`, or sorted first. Two builds of one program must give the same bytes.

**Tests**

- A test of compiled Java goes through `assert_fixture_parity_all_modes` (`crates/brolgac/tests/differential/common.rs`), which runs the fixture as an unoptimized build, an optimized build and a JIT run, and compares exit status, standard output and standard error with the JVM's. A test that reads the printed IR uses `assert_fixture_parity_keeping_ir`, which runs the same three. A test that needs a single optimized build uses `assert_differential_parity`. Both build through `test_build`, which is what lets `just build-configs` run the same test with the optimizer off, with proofs trusted and with symbols kept (principle 1).
- The differential tests are one test binary, `crates/brolgac/tests/differential.rs`, whose modules live in `crates/brolgac/tests/differential/`. A new test goes in the module for what it covers: `language` (semantics, class initialization, lambdas, linkage), `optimizer` (what is proven and removed), `strings`, `collections`, `time`, `locale`, `io`, `runtime` (collector, stack traces, limits, signals), `build` (options, project file, caches, linker), `classpath` (jars, resources, bundles, providers), `programs` (JIT, fuzz programs). A helper used by two modules goes in `common`.
- `check_mode.rs` runs the whole-program and the reachable check on the `.java` files under `tests/fixtures/` and fails on any finding. A fixture that must produce findings goes in `tests/fixtures/findings/`, which it skips. A fixture whose gaps sit only in code that cannot execute goes in `tests/fixtures/gaps/`, which gets the reachable check alone.
- A test that asserts optimizer IR or `opt_stats` guards those assertions with `if optimizer_runs()`, so `BROLGAC_TEST_BUILD=unopt` still passes.
- A test name says what holds, with no `test_` prefix.
- No bare `#[ignore]`. A test Miri cannot run is `#[cfg_attr(miri, ignore = "reason")]`.
- A unit test sits in `#[cfg(test)] mod tests` at the foot of its file.
- Run `just build-configs` after any change to how the optimizer is switched on or off, to the proof checks, or to `test_build` in the differential tests.
- The `check` part of `just verify` derives the `unopt` and `notrap` samples from what each differential test compiles and compares them with `scripts/verify_samples.py`. The summary names the tests the `unopt` list lacks. The part fails when it lacks more than 10, when one of its tests compiles nothing, or when a `notrap` test drops out of the first 36. Then run `just build-config-sample` and paste the lists.
- A compile is logged under its thread's name, which libtest sets to the test. A test that compiles on a thread of its own starts it with `spawn_in_test`; an unnamed thread panics.

**Lints**

- A new `#[allow(…)]` carries its reason in the attribute (`reason = "…"`). The workspace lint `allow_attributes_without_reason` warns without one.

## Things that have bitten us

- **Fixtures compile against the real JDK.** `javac` resolves calls against OpenJDK's signatures, so the standard library must match the JDK's exact descriptors, such as every fixed arity of `Set.of` and `Instant.plus(TemporalAmount)`, and its `throws` clauses (decision 0048). The library builds with `javac -Xlint:all,-serial -Werror`. Every `native` library method needs an `INTRINSICS` entry in `crates/brolgac/src/lowering.rs`, and no intrinsic may stand in for a Java body (`stdlib_natives_match_runtime_intrinsics`).
- **GC timing in tests.** `just gc-stress` collects on every allocation. A runtime test outside `gc.rs` that depends on when a collection happens sets the interval through `crate::gc::set_stress_interval`.
- **Process-wide runtime state.** `JRT_GC_ALLOC` and `JRT_PENDING_EXCEPTION` are process-wide, while `GcState` is thread-local. Only one thread may run Java code at a time. Every user calls `reset_runtime` before its first allocation, under `TEST_LOCK` or `JIT_EXEC_LOCK`. A thread-local destructor must not write process-wide state, because it runs after the lock is released.
- **Inline fast paths must leave the heap exactly as the runtime would.** Slot header fields, full zeroing of the aligned payload, and live-byte accounting. Stress mode must still route every allocation through the runtime.
- **A `TempDir` in a `static` is never removed.** Rust does not drop statics at exit, so such a folder outlives every process that makes it. Keep shared test folders in the build folder instead.
- **A new fixture can expose an old bug.** When a new test fails, run it against unmodified `main` before blaming the change.
- **Benchmarks.** Compare builds in one session, pinned to one core with `taskset` (`AGENTS.local.md` names the core where that file exists) and timed with `hyperfine -N -w 3 -r 30`. Check that output checksums match. A change of a few percent with byte-identical machine code is code placement.
- **When `perf` is unavailable** (`perf_event_paranoid` above 2 and no root), count calls with `gdb` breakpoints and `ignore`.
- **`cargo remove` edits the root manifest.** Run in any member, it deletes `[profile.test.package.brolgac]` from the root `Cargo.toml`, because no other member depends on that crate. Tests then build the compiler unoptimized and run far slower. Check the root `Cargo.toml` diff after `cargo remove` or `cargo add`.
- **No package depends on itself.** A `[dev-dependencies]` entry that points at its own package to switch on a feature for tests makes `--features <package>/<feature>` ambiguous and breaks tools that read `cargo metadata`. A feature that only tests need is passed by `scripts/verify.py` and the `justfile` (decision 0072).
- **The runtime checks some of its own rules by test and debug assertion.** Read "Rules the runtime checks itself" in `docs/agents/recipes.md` before changing `crates/brolga-rt`.
- **A declared interface type proves nothing, and a call argument is not narrowed.** The verifier treats an interface type as `Object`, so no stage acts on one without a checked fact (decisions 0104, 0115), and the optimizer may not assume a narrow parameter holds a value in its type's range (decision 0107). An op emitted before a call must also work when the build lacks the call's type, with no panic and no proof (decision 0115).
- **Classify every CLI option.** A new option goes into `CliOption`, and a test in `just check` fails until it is classified and `--help` agrees (decision 0017). The owner decides an option's name. A name an implementer or a reviewer proposes is provisional, is said to be so in the issue, and is confirmed by the owner before the next release (`docs/releases/RELEASING.md`).
- **Dependency surveys read bytecode, not imports.** A class can reach a library through a parameter type. Use the compiler's `--check` mode, or `jdeps -verbose:class -filter:none`.

## Third-party code

- Corpus programs and candidate libraries are fetched at pinned commits. They are not copied into this repo unless the licence clearly allows it and the owner agrees.
- Read a program before adding it to a corpus tier.
- Compile third-party code on the host with `javac -proc:none`, so no annotation processor runs.
- Execute third-party code, on the JVM or as a native binary, only inside a container: `docker run --rm --network none --read-only --cap-drop ALL --security-opt no-new-privileges --pids-limit 256 --memory 2g --user 65534:65534`, with sources mounted read-only. `scripts/corpus_run.py` does this.
- Never run a whole third-party test folder unread. Such folders contain socket, process and file tests.
- OpenJDK source is GPLv2 with the Classpath exception. Do not copy it into this repo without the owner's decision.
- Do not open OpenJDK's source while writing standard library code, and do not reproduce its implementation: its code, its internal structure, or its control flow, whether read or recalled from memory. The specification is the JDK API documentation, the JLS and JVMS, and what a probe program prints on the real JVM. A library design shows that derivation: which probe or document settled each behaviour, and why each internal interface exists. A generic name that happens to match one inside the JDK is not a violation; a copied internal design is.
- **Never read an OpenJDK test body** (decision 0014). The `jtreg` tests run unread behind `scripts/jtreg_run.py`; triage from our own error output and write reproductions from the API documentation.
- **Start from TeaVM.** Before writing a library class or package, check the pinned TeaVM checkout (`scripts/corpus_fetch.py --only teavm-classlib` fetches it). Where it exists, import it with `scripts/classlib_import.py import`, keep its upstream licence header and change notice intact, and run `scripts/classlib_import.py mark` after a hand edit (`derive` when splitting a file). `classlib_import.py lint`, which `just check` runs, fails on an unmarked edit, a changed header, or a class that exists in both `jstdlib/` and `classlib/src/`. Writing our own instead needs a stated reason (host coupling, a measured fidelity or performance failure), recorded as a decision.
- `deny.toml`'s licence allow list is the one in `scripts/third_party.py` (`LICENCES` plus the exceptions). `third_party.py selftest`, which `just check` runs, fails when the two differ, so change the script's list first. A crate that `cargo deny` flags gets a decision from the owner, and no exception is added only to make the check pass.
