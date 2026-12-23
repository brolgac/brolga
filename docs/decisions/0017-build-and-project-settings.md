# 0017: Build settings never change behaviour; project settings live in a file

- Status: adopted; 0186 lets the project file name a mode, which changes no behaviour
- Date: 2026-12-05

## Decision

Settings are of two kinds.

- A **build setting** varies from one invocation to the next: optimization level, debug or release, collector, proof traps, timings. It may change time, memory and binary size, and never what a correct program does. Every such configuration passes the same differential tests.
- A **project setting** changes behaviour: whether assertions are on, the main class, the classpath, which resources are included, and any future choice of initialization order. It lives in the project's configuration file (`brolga.toml`), which every build reads. A command-line override is allowed, and the build prints each one. The compiled program can print the project settings it was built with.

## Context

Design principle 1 said that no compiler option may change what a program prints. That was already untrue of `-ea`, `--max-heap` and `--stack-size`, and it ruled out an initialize-at-startup setting that serverless programs have a real use for.

The owner's correction, 2026-12-05: a developer works with a debug build, makes a release build, validates once more and ships; those two must behave the same. A setting that changes behaviour is a semi-permanent property of the project, and belongs in a file so that forgetting a flag cannot change anything important.

## Evidence

Reasoning, not measurement. The failure being prevented is a project setting passed as a flag: a release script or a CI command line that drifts from the developer's, and a shipped program that differs from the tested one with no error anywhere. Java's own convention for `-ea`, on in development and off in production, is an instance, and assertions with side effects are a known source of bugs for that reason.

## Consequences

- Principle 1 in `AGENTS.md` is reworded to this.
- Assertions are a project setting. Debug and release builds agree on them unless a project chooses otherwise, visibly.
- No behaviour-changing option is added as a bare flag from now on. The configuration file comes before the first such option.
- "It is a project setting" must not excuse an optimization that is subtly wrong. The test: the setting exists to change behaviour and says what it changes. A setting that exists to go faster is a build setting and may change nothing.

## As built

`brolga.toml`, 2026-12-06.

- **Contents.** Six settings under `[program]`: `main`, `classpath`, `resources`, `assertions`, `max-heap`, `stack-size`. Each stays a command-line option that overrides the file. A build setting or an unknown key in the file is an error. Paths are relative to the file.
- **Discovery.** The first `brolga.toml` from the current directory upward, stopping after a directory that holds `.git` as a folder or a file, so a file above the repository never applies. `--project <file>` names one and `--no-project` ignores any; every tool script passes `--no-project`.
- **Reporting.** A build that writes a binary prints each override on stderr. With no file it prints one line when the command line sets assertions, a limit or resources, and nothing for `main` and `classpath`, which say which program is built. `--check --format=json` carries the overrides. `--run` prints nothing about settings, because its streams are the program's and are compared with the JVM's.
- **The binary records its settings** in section `.brolga.settings`: compiler version, whether a file applied, the merged table, the resolved `main`, the overrides, and the CPU level the code was generated for (decision 0037; a `native` build differs between build machines and says so). A class path entry is recorded as written only when it stays below the folder it is relative to; an absolute entry, or one that climbs out with `..`, is recorded as its last component (amended 2026-12-06: the record used to keep every entry as typed, so one library folder at two absolute paths gave binaries differing in 42,987 bytes and carrying the build machine's path; they are now identical). Given up: the record no longer says where an outside entry was, only its name, and that name still ships. Printing the full path from the binary would have to be opt-in. `brolgac --settings <binary>` prints the record. It holds no time and no path of the build machine, and two builds of the same sources are byte-identical wherever they live. The section is kept by an undefined-symbol reference in the link, because GNU ld 2.46 drops it under `--gc-sections` even when it is marked retained. Other linkers are untested.
- **Assertions.** `assertions = true` is `java -ea`: every class outside `java.*`, off by default, as on the JVM.
- **Deployment overrides.** `BROLGA_MAX_HEAP` and `BROLGA_STACK_SIZE` stay, read when the program starts, as `-Xmx` is on a `java` command line. Discovery walking up parents and these two variables were the reviewer's calls and are cheap to reverse.
- **Principle 1, tested.** `BROLGAC_TEST_BUILD=unopt|notrap` runs every differential test with the optimizer off or with proof traps off. Both pass 193 of 193, with no difference in output, stderr or exit status. Ten tests that assert an optimization fired skip that assertion with the optimizer off and keep their JVM comparison. `just verify` runs a fixed sample in each configuration: the 30 tests that compile something only with the optimizer on, and the 18 whose compiles remove the most trapped checks. `scripts/build_config_sample.py` derives both lists, and a part fails when a named test no longer exists. The sample adds 28.6 s to verify on the reference machine (243.7 to 272.3 s, one round); the full runs added 107 s and stay available as `just build-configs`.
- **Every option is classified.** Arguments parse through one enum, `CliOption`, and a test classifies each variant as a project setting, a build setting, a toolchain input or a mode with an exhaustive match. A new option fails `just check` until it is classified, and a test checks that `--help` and the enum agree. A plain `cargo build` does not refuse an unclassified option, and environment variables are not covered.
- **Not built.** No per-class assertion switches and no `-esa`.

## What would reopen it

A project setting that genuinely needs to differ between a developer's build and the shipped one, which this record treats as the hazard and not the use case.
