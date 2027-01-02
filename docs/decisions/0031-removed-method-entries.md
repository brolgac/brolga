# 0031: Removed methods get short machine-code entries, encoded per architecture

- Status: adopted
- Date: 2026-12-06

## Decision

A method that reachability removed, but that a vtable, itable or enum registration still names, gets a 10-byte entry of hand-encoded x86-64 code under a local symbol `jremoved_<n>`: it loads the offset of the method's name and jumps to one shared tail, which loads the name table and jumps to `jrt_removed_method_index`. That function prints the name and aborts. Before, each such method got a function compiled through Cranelift.

On any other target architecture the compiler returns an error where these entries would be emitted.

## Evidence

- Instructions retired by the release compiler, main `0ed2ed2` against the branch, reference machine, smallest of 5: hello −4.63%, gateway −2.11%, exp4j −3.40%, nbody-1 −2.56%.
- Binary size: hello −66 KB, gateway −104 KB. The name table costs 4 bytes per name more than the old strings (+1,808 bytes of `.rodata` on hello) against −31,092 bytes of `.strtab`.
- The abort message is byte-identical in all five dispatch cases, in AOT and JIT tests that compare the whole of stderr.
- Tests decode both pieces and the table with a disassembler library.

## Given up

- A second target architecture needs its own encoding of the two pieces. Neither `PROGRESS.md` nor the README claimed another architecture when this was adopted.
- A debugger backtrace no longer has a frame named after the removed method. The message names it, and `perf` and `gdb` show `jremoved_<n>`.

## What would reopen it

- Work on a second target architecture (aarch64 first).
- A Cranelift API that defines a function from IR as cheaply as from bytes.

## Amendment, 2026-12-06: aarch64

The condition "work on a second target architecture" was met the same day. The entries now have an aarch64 encoding beside the x86-64 one: an entry is `movz w0`, `movk w0`, `b tail` (12 bytes), and the tail is `adrp x1`, `add x1`, `b jrt_removed_method_index`. The tail reaches the name table page-relatively, so the in-process JIT keeps a run's code and data in one reserved region on aarch64. The abort message is byte-identical in all five dispatch cases, AOT and JIT, on both architectures. Any other architecture is still refused with an error. The x86-64 evidence above is unchanged.

## Amendment, 2027-01-01

The name of a removed method is three offsets into a pool that holds each class, method and descriptor once (0295). The entries, the shared tail and the message are unchanged, and the function that prints the message is now `jrt_removed_method_index_v2`.
