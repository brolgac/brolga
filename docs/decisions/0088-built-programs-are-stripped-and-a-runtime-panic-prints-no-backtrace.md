# 0088: Built programs are stripped by default, and a runtime panic prints no backtrace

- Status: adopted
- Date: 2026-12-11

## Decision

A build passes `-Wl,--strip-all` to the linker, so the executable has no symbol table or debug sections. `--no-strip` keeps them for `gdb` and `perf`; it is a build setting (principle 1), and a program prints the same either way (issue 146). The owner chose the default: few users need symbols, and they cost about 4 MB.

To keep that promise, a built executable installs a panic hook at the start of `main`. A runtime panic prints `brolga runtime panicked at <file>:<line>` with its message and aborts, with no backtrace. Rust's default hook prints a backtrace there, whose function names come from the symbol table and so differ between the two forms. The JIT does not install the hook, because it shares the compiler's process.

## Evidence

- Sizes on the build host: hello 5,377,904 to 1,057,992 bytes, wordcount 7,186,640 to 2,622,712, timesheet 10,814,072 to 5,890,056. The linker flag gives the same bytes as running `strip` afterwards, and writes nothing beside the output (decision 0083).
- Build time: hello retires 4.8% fewer instructions and timesheet 0.5% fewer; the compile budget moved down on all four programs and was not re-recorded.
- All 352 differential tests pass stripped (`check`, `gc-stress`) and with symbols (`asan`, which keeps them so sanitizer reports name functions); `just build-configs` passes 351 of 351 in `symbols`, `unopt` and `notrap`.
- `a_program_prints_the_same_stripped_and_with_symbols` compares both forms with the JVM, and a runtime panic under `RUST_BACKTRACE` unset, `0`, `1` and `full`.
- Nothing in the runtime reads its own symbols; Java stack traces come from the compiler's frame table.

## What is given up

- A runtime panic gives no backtrace in either form. To get one, build with `--no-strip` and run under `gdb`.
- A core dump from a default build has no function names.
- If the Rust heap itself runs out with `RUST_BACKTRACE` set, Rust's allocation-error handler prints a backtrace that differs between the forms. Replacing it needs an unstable API. This was read in the standard library and not triggered.
- Only GNU ld on x86-64 was tried.

## What would reopen it

A user who needs a backtrace from a runtime panic in a default build, or a stable way to replace the allocation-error handler.

## Amended 2026-12-21: what stripping means on macOS (issue 523)

A stripped macOS binary still has a symbol table, because the system's own loader needs some of it. The link leaves out debug information and the names of the program's methods. A build with `--no-strip` keeps the names and still leaves out debug information (`-S`), because it would hold paths of the build machine.
