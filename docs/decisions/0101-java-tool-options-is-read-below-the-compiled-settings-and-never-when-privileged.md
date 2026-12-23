# 0101: `JAVA_TOOL_OPTIONS` is read below the compiled settings, and never by a privileged process

- Status: adopted (listed differences from the JVM)
- Date: 2026-12-12

## Decision

A built program reads `JAVA_TOOL_OPTIONS` at start-up as the JVM does: `-Dname=value`, `-Xmx`, `-Xss`, `-XX:MaxHeapSize=` and `-XX:ThreadStackSize=`, with the JVM's `Picked up` line on standard error. Three rules bound it.

1. **Precedence.** A limit compiled in (`--max-heap`, `--stack-size`, the project file) wins over the variable. Those settings are this compiler's command line, and on the JVM the command line wins over the variable in both directions. `BROLGA_MAX_HEAP` and `BROLGA_STACK_SIZE` rank above both, because they are per-run settings of this program and the tool variable is host-wide.
2. **Privilege.** The variable is ignored when `getauxval(AT_SECURE)` is non-zero: a set-user-ID or set-group-ID program, or one with file capabilities run by another user.
3. **Unknown options.** An option that would set a limit in a spelling this runtime does not honour (`-XX:MaxRAM*`, `-XX:MinRAMPercentage`, `-xmx`, `-xss`) is refused by name and the program does not start. Any other option this runtime does not handle stops the program before `main` with the JVM's message and status for that form of option, followed by one line that names `-XX:+IgnoreUnrecognizedVMOptions`. With that flag on in the variable (the last `+` or `-` setting counts, as on the JVM), each such option is skipped with one line on standard error. The flag also skips options the JVM itself knows and this runtime does not, such as `-XX:+UseG1GC`; the limit spellings above are refused with or without it. (The owner's ruling, 2026-12-12, issue 218; it replaced "ignored with one line on standard error". Every form was probed on OpenJDK 25.0.5.1.)

`-Duser.dir` moves the folder that `java.nio.file` resolves relative paths against, in every call, and leaves `java.io` on the working directory, as on the JVM.

Amended 2026-12-12 (issue 209): the same rule covers the runtime's own variables. `BROLGA_MAX_HEAP`, `BROLGA_STACK_SIZE`, `JRT_GC_STRESS`, `JRT_STACK_HIGH_WATER` and `JRT_TASK_STACK_HIGH_WATER` (test builds only, since cooperative threads stage 2) are read only through `privilege::own_variable`, and a privileged process ignores them. A test fails when the runtime reads the environment anywhere else, apart from `System.getenv` and the locale variables. One adversarial review found no path around it.

Amended 2026-12-12 (issue 210): a privileged process prints no address when it fails. The panic hook is the first call in `main` and reads no variable. An allocation failure is not a panic: std's own hook for it reads `RUST_BACKTRACE` whatever panic hook is set, and a caller can force one by lowering the address-space limit, which survives into a set-user-ID program (reproduced on a built `hello`: `ulimit -v 4200` with `RUST_BACKTRACE=full` printed 13 load addresses). So a privileged process removes `RUST_BACKTRACE` from its environment before its first allocation, and `System.getenv` then returns null for it there; an unprivileged process keeps the variable, as a JVM would. The collector's corruption messages and the scheduler's debug output print no address in any process. `RUST_LIB_BACKTRACE` is left alone, because only `Backtrace::capture` reads it and the runtime never calls that.

Amended 2026-12-21 (issue 522): on macOS a process counts as privileged when `issetugid()` is not zero, or when its effective and real user ids differ, or its effective and real group ids differ. macOS has no `AT_SECURE`. `issetugid()` alone isn't enough. xnu's `exec_handle_sugid` clears the flag at every `exec`. It sets it again for a set-user-ID file whose owner is not the caller's effective user, for a set-group-ID file whose group the caller is not in, and for a policy transition to a disjoint credential. So the flag is 0 in a plain program that a set-user-ID wrapper starts with its raised id, and 0 in a set-group-ID program that a member of the group starts. The id comparison catches both. So the rule is wider than Apple's: in a set-group-ID program whose caller is in the group, the runtime ignores its variables although macOS sets no flag. Linux sets `AT_SECURE` in the first case. An adversarial review found it before the merge by reading Apple's source, and the same two C programs on Linux show the flag set. A Mac has shown the second case (macOS 27.2), and the runtime's own code ignores its variables there. The release probe checks both cases (issue 538). Given up: a program with a code-signing entitlement or a privacy grant isn't recognised. An entitlement can be read with `SecTaskCopyValueForEntitlement`, but that call is in Security.framework, and the runtime doesn't link it. A wrapper that makes both ids equal before `exec` has to clean the environment itself, on both systems. Apple's libc tests `issetugid()` alone before `setlocale` obeys `PATH_LOCALE`. So on macOS a privileged process also removes that variable at start-up, next to `RUST_BACKTRACE`, and `System.getenv` returns null for it there (issue 560). Apple's `localtime_r` reads the file that a path in `TZ` names in the same case. So a privileged process on macOS also removes `TZ` when it starts with `/`, after one optional `:`, or has a `..` in it. The name of a zone stays, because Apple's libc looks for it in the system's folder only (issue 597). CoreFoundation, which names the language of the system settings, also goes by `issetugid()` when it decides whether the caller may choose the preferences it reads. So a privileged process on macOS doesn't ask it, and takes its default locale from the environment alone (issue 571).

## Context

Issue 125: a built program passed `-Dname=value` to `main` as an argument, and the JVM launcher's options had no equivalent. The owner chose the JVM's own variable over a new one (principle 11). The change lets the environment set system properties and both limits, so one adversarial review ran before merge. It found the privilege check and the parsing sound and three defects, all fixed before merge: the variable outranked the compiled limits; `-Duser.dir` moved `toAbsolutePath` and `toRealPath` while opens and writes stayed on the working directory, so a containment check could pass for a file outside its base; and a limit in another spelling was dropped silently, which with no default heap limit removed a deployer's limit.

## Evidence

- JVM probes on OpenJDK 25.0.5.1: with the variable at `-Xmx64m` and `-Xmx128m` on the command line the heap is 128 MiB, and with the two swapped it is 64 MiB.
- Seven differential tests that failed on the reviewed tree and pass now, among them an open and a write under `-Duser.dir` and a relative `user.dir` in `getCanonicalPath`.
- `getauxval(3)`, `ld.so(8)` and `capabilities(7)` for what sets `AT_SECURE`; a C probe saw the entry present in a dynamic and a static binary.
- The change tier ran every part on `main`'s tip and passed, compile budget included. A first design that looked up the locale in Java cost 19.4% on one budget program and was moved into the runtime.
- A real set-user-ID run, by the owner on 2026-12-12: a program built at `f45d0ab`, owned by `nobody` with the set-user-ID bit, was started with a bad value in `BROLGA_MAX_HEAP`, `BROLGA_STACK_SIZE`, `JRT_GC_STRESS` and `JAVA_TOOL_OPTIONS`. It ran and exited 0. The same file without the bit aborted on the bad values. A program built on 2026-12-07, before the change, aborted in both runs.

## What is given up

- Not verified: what the JVM itself does with the variable in a set-user-ID process. The probe needs root and is held for the owner (`reports/setuid-probe-125.sh`). Ignoring the variable there is the conservative choice either way.
- A service that forwards an attacker's environment to a built program without a change of privilege gets no protection, as with the JVM.
- What the JVM does with the variable in a set-user-ID process stays unverified. The owner's probe on 2026-12-12 could not answer it: a set-user-ID copy of the JDK's `java` does not start, because it cannot find `libjli.so`.
- `-Xss` below the JVM's minimum is accepted here; `-XX:ThreadStackSize` with a size suffix, `line.separator` and `stdout.encoding` from `-D` are not handled. Each is on the status row or an issue.
- The `Picked up` line echoes the whole value, secrets in `-D` options included, as on the JVM.

## What would reopen it

The set-user-ID probe showing the JVM reads the variable there, or a deployment that needs the variable to raise a compiled limit.
