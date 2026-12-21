# 0045: `--check --throws` reports the exceptions that can escape a method

- Status: adopted
- Date: 2026-12-07

## Decision

`brolgac --check --main X --throws <method>` and `--throws-all` print, as JSON (schema version 1), every exception class that can escape a method of the program as compiled.

- The analysis reads the `java` dialect after the optimizer, so a check the optimizer removed contributes nothing.
- The answer is a whole-program fact. Every response says so in `analysis_scope`: a method called from other code could throw more.
- Every concrete `Throwable` subclass is tracked. Two sources are left out by policy and named in `runtime_errors` in every response: `OutOfMemoryError` from an allocation and `StackOverflowError` from the stack check, with the `NoClassDefFoundError` that follows only from one of those ending a class initializer.
- Each runtime function declares what it throws on `brolga_rt::RuntimeFnSpec`, the one table the compiler reads.
- In debug builds the runtime checks that table as it runs. Each throwing entry opens with `enter_runtime_entry!(<its own name>)`, and the runtime's throw point asserts that the exception is declared by an active entry. A throw with no active entry also fails. Release builds contain none of this.
- Normal compilation and plain `--check` do not run the analysis. Neither `brolga.toml` nor codegen reads its result.

## Evidence

- `throws_query_matches_jvm_evidence_and_paired_eliminations` runs `tests/fixtures/ThrowsQueryCases.java` on OpenJDK 25. All 40 methods that throw there list the class the JVM threw. All 10 paired methods, where the optimizer removes the check, list nothing.
- All 88 throwing runtime functions were read against their declared sets.
- `runtime_entry_guards_match_specs` fails when a throwing entry has no guard, when a guard names another entry, and when a guard names a function that is not a runtime entry. Each was tried on `jrt_parse_double` and failed naming it.
- Removing `NumberFormatException` from `jrt_parse_double`'s declared set aborted `float_parsing_matches_openjdk` in all three modes, naming the entry and the exception.
- Release runtime code is unchanged: 0 of 238 `.text.jrt_*` sections differ from the base.
- Compile budget, base against head with one codegen unit, five runs: +0.05% to +0.08% on the four programs and +0.01% on plain `--check` of the gateway.
- `--throws-all` on the gateway takes 6.03 billion instructions, 1.24 s, which is 14.8% fewer than `--check --perf`. Of its 110 methods, 54 list no exception, 17 list one to three, and 39 list four or more.
- The full verification run passed on the merged tree.

## Given up

- No answer for a library used by unknown callers. Sets rest on the bodies and the instantiated classes of this program.
- Virtual and interface calls use the class hierarchy without narrowing the receiver, so calls such as `Object.toString` and `Function.apply` over-approximate. That accounts for most of the 39 gateway methods with four or more.
- A thrown value whose origin is a parameter, field or call result adds `NullPointerException` even when it is never null.
- `AssertionError` is listed whenever reachable, whatever the assertion setting.
- A class-initialization guard on a class whose initializer can throw lists `NoClassDefFoundError` even where only the first use can run.
- The run-time check of the runtime table covers only the throw paths the tests execute. The other paths rest on the reading of all 88.
- `runtime_entry_guards_match_specs` reads the runtime's source text, so it depends on how entries are written (`pub extern "C" fn`, guard as the first statement).

## What would reopen it

- A need for sets that hold for a library on its own.
- Receiver narrowing at dispatch, which would shrink the over-approximation.
- Using the result: a finding for a declared exception that cannot be thrown or a `catch` that cannot be reached, assertions in the project file, or dropping the pending-exception check after a call proven not to throw.
