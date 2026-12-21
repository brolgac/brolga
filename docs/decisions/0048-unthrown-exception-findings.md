# 0048: Findings for declared checked exceptions never thrown and for unreachable catch clauses

- Status: adopted
- Date: 2026-12-07

## Decision

`brolgac --check --main <class> --check-exceptions=immediate|transitive` adds an `exceptions` section to the check report. It has four finding kinds, kept apart in type, JSON tag and wording:

- `local_unthrown_declared_exception` and `local_unreachable_catch` hold in any program that contains the method. They are computed on the `java` dialect before optimization.
- `whole_program_unthrown_declared_exception` and `whole_program_unreachable_catch` hold only for this program's closed world. They are reported only with `--check-exceptions=transitive`, and never repeat a local finding.

A `throws` clause is not reported when a contract needs it: an overridden declaration above, or an override below that throws. `main`, synthetic classes and methods, bridges, abstract and native methods, library methods and unreachable methods are excluded. Only checked exceptions are considered. Plain `--check` output is unchanged.

The library's declared checked exceptions must equal the JDK's, because user code was compiled against the JDK's signatures. The test `stdlib_declared_checked_exceptions_match_build_jdk` compares every public or protected library method and constructor with the build JDK's class files.

The flag spelling is provisional until the owner confirms it.

The owner chose the spelling on 2026-12-09 (issue 24): `immediate` was `local` and `transitive` was `whole-program` until then, under a flag named `--exceptions` whose value was optional. The finding kinds keep `whole_program_` in their names. With the same change every option that takes a value accepts `--name=value` and `--name value`; a separate value that starts with `-` and a repeated value option are errors.

## Evidence

- 165 analyzed programs (the gateway slice and the corpus): 24 findings, each read in its Java source and judged right. The gateway has none.
- Library against JDK 25: 386 classes, 4,250 methods and constructors compared. Two mismatches, both in `classlib`'s `ByteArrayInputStream` (`close()` lacked `throws IOException`; `readAllBytes()` declared one), fixed.
- Fixture `UnthrownFindingsCases.java` pairs every must-appear case with a must-not-appear case and runs on the JVM, which shows each reachable `catch` executing.
- Cost, retired instructions on the build host (i9-13900HX), minimum of 5: normal builds within 0.6% of the recorded budget; plain `--check` +0.07% to +0.17% with byte-identical JSON; `--check-exceptions=immediate` +14% to +24% over plain `--check`; `--check-exceptions=transitive` +36% to +89%.

## What is given up

- `--check-exceptions` needs `--main`. A library cannot be checked without an entry point.
- A `catch` of `Throwable`, `Error`, `VirtualMachineError`, `OutOfMemoryError` or `StackOverflowError` is never reported, because the exception analysis leaves out implicit heap and stack errors and `javac` writes such handlers for try-with-resources.
- A redundant subtype in a `throws` clause is not reported.
- The check lifts the program a second time, as `--perf` and `--throws` do.

## What would reopen it

- A wrong finding on real code: the kind is withdrawn until a fixture pins the case.
- A need to check a library with no entry point.
- `--check-exceptions` time becoming a complaint on large programs.
