# 0191: A call to C with a struct, variable arguments or `errno` is sorted at run time

- Status: adopted
- Date: 2026-12-23, evidence of 2026-12-28
- Issue: #614

## Decision

A downcall handle whose arguments and result are numbers and pointers is called where the `invokeExact` stands (decision 0180). A handle with a struct or union, variable arguments or captured `errno` takes another path:

- The runtime sorts the signature by the rules of the platform's calling convention, once for each distinct encoded signature (`c_abi.rs`, `c_marshal.rs`).
- A block of native memory takes copies of the arguments, and an assembly routine loads the registers and the stack from it and calls the function (`c_marshal.rs`). There is one for each architecture, and one for Windows.

A routed handle has its own subclass. `Router.possible()` asks the existing whole-program facts mechanism whether the routed factory is reachable. Reachability folds the query before optimization, so a program without that factory keeps the original scalar entry and call. A returning routed arm left until code generation prevents Java load hoisting even when the backend removes it; moving the cast into that arm also preserves the scalar loop's register use.

Routed calls use the existing callback boundary mechanism and acquire the lifetimes of every segment C uses. Critical calls route through the same preparation, mark the critical interval and terminate with a report if C calls Java. Heap-backed segments are not implemented; `critical(true)` currently accepts native segments only. Struct callback arguments and results are explicitly refused before a stub is made.

The path keeps every rule that decision 0180 sets for a call to C. The routine carries unwind directives, because a later stop signal has to find a call that hangs (decision 0181).

## Context

The descriptor of a function is a value that a program can compute, so a build doesn't know it (principle 15). Cranelift 0.139.1 cannot express these calls either (`Signature` and `ArgumentPurpose` in its source):

- It can't set `%al`, which a variadic call on x86-64 needs.
- It has struct arguments on x86-64 only.
- It can't place variable arguments on the stack as Apple's convention asks.

## Evidence

- `calls_to_c_with_random_structs_match_openjdk` compares generated C signatures with OpenJDK 25 on x86-64 Linux, in unoptimized AOT, optimized AOT and JIT modes. The extended generator includes nested unions, arrays of structs, register/stack boundaries and variadic aggregates. Seeds 0 through 19 cover 3,000 random signatures, besides its 117 deterministic signatures.
- Flipping a general result-register bit and flipping stack argument words each make that differential test fail in all three modes. Collection-on-every-allocation checks include computed descriptors and independent scope holds across callbacks.
- `a_routed_native_call_keeps_the_bits_of_a_boolean_argument` compares crafted bytecode that passes out-of-range boolean carriers, in both direct and routed calls. The carrier byte is preserved; Java call arguments are not narrowed to one bit.
- `ForeignStructs` compares descriptor refusals, allocator behavior, captured state and bound/unbound slot limits with the JVM. `ForeignComputedStructs` uses one invocation site for register, vector and memory-return layouts. `ForeignStructCallbackCall` checks copied sources and held function, callback, state and result arenas across collection.
- On the sandbox, release-built HelloCost and a HashMap program have the same file and `.text` sizes as main: 751,136 / 468,450 bytes and 878,112 / 536,418 bytes. With the same library classes and runtime, each entire binary is byte-identical between the old and new compilers. The scalar call benchmark also gives byte-identical binaries in that controlled comparison. Comparing different libraries and runtime builds changes bytes even where sizes are flat (the procedure in `docs/reachability.md`).
- Thirty CPU-pinned process runs of ten million C `abs` calls took 37.4 ± 3.3 ms on main and 35.2 ± 2.7 ms on the port, with matching JVM checksums. Earlier returning-arm versions regressed; the retained whole-program fact and separate scalar entry remove that regression. These are shared-machine process measurements, not isolated call latency.
- **Linux AArch64:** on a Graviton machine, 1,101 signatures print what a C caller of the same functions prints: without the optimizer, with it, from memory, and with a collection at every allocation. In 30,000 random signatures every value reached C and came back right, with the C side built by gcc and again by clang. The C compiler is the reference there.
- **macOS:** on an M5 Ultra with macOS 27.2, 30,000 random signatures reach C and come back right, with the C side built by Apple's clang, and the default sample also with a collection at every allocation. `tests/probes/AppleArgumentPlaces.c` finds no difference in where clang puts an argument (#1058).
- **Windows on x86-64:** 2,707 signatures reach C and come back right, 2,590 of them random. The C side was built with MinGW-w64's gcc, and the programs ran on Windows 11 and under Wine 10 (#1082). The C compiler is the reference there. gcc and clang disagree about a function that returns an empty struct: clang passes the address of the result, gcc passes nothing. The program follows clang, and Microsoft's rule for "other sizes".

## What is given up

The speed of a direct call for routed signatures. Each routed call allocates a frame, its object and bits arrays, an argument-values array, a temporary native values vector and a block of native memory. The native plan cache retains each distinct encoding for the process lifetime. A reused-allocator benchmark of 100,000 calls returning an eight-byte struct took 32.1 ± 1.4 ms on the sandbox, including Java field accesses and process startup. This is not pure marshalling latency.

**A program that lays out a struct in memory and passes only numbers and pointers to C pays too.** The build can't tell it from one that passes the struct, because both make a group layout and call `FunctionDescriptor.of`, which takes any layout. Such a program runs 2.15 times the instructions in a loop of calls that do nothing else, and takes 59 ms instead of 44 for 15 million calls. It grows by 57 KB of code, 106 KB as a file.

Putting the new path into a function that is never inlined left 1.4 times the instructions and the same size, and a call that hangs was no longer reported at its source line, so it was dropped. What is left to try is to look at the descriptors that reach each call.

**A `critical` call takes the new path even when it passes only numbers.** It costs 1,220 instructions, and a plain call costs 64. The option promises less work and gives more here. Such a call could stay direct and only set the flag.

Heap segments remain a library gap, so the heap part of `critical(true)` is not implemented. Struct callbacks remain an explicit refusal. The measurements do not establish callback throughput.

## What would reopen it

- A program spends its time in such calls, or in plain calls beside struct layouts.
- The code generator can express variadic calls and struct arguments on both architectures.
