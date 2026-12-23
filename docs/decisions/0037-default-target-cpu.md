# 0037: x86-64 binaries target x86-64-v2 by default; the build machine's CPU is an opt-in

- Status: adopted
- Date: 2026-12-06

## Decision

On x86-64 a built binary uses the x86-64-v2 feature level, whatever CPU built it. `--target-cpu=native` opts into every feature the build machine reports, and the binary's settings record names the level. `--run` keeps host detection, since it runs where it compiles. On aarch64 a built binary uses ARMv8.0, and its record says `armv8.0-a`.

It is a build setting under principle 1: it changes speed and which CPUs run a binary, never what the binary prints. It is recorded all the same, because a natively built binary can stop with an illegal instruction on another CPU.

## Evidence

- Before this, code generation asked Cranelift to detect the host. On the reference machine nbody held 297 AVX-encoded instructions and would not start on a CPU without AVX.
- The ten benchmark programs on the reference machine (i9-13900HX), compiled for native, Cranelift's v3 preset, v3 with AVX, and v2; 30 runs each on one core, plus callgrind. Wall time at v2 is within ±0.4% of native on eight programs; nbody is 1.2% faster at v2 and storage about 1% faster. Instructions rise only in floating-point code (nbody +11.8%, all SSE register copies). `.text` is 192 bytes smaller. All 30 builds print what the JVM prints.
- No level changes floating-point results: Cranelift emits FMA only for an explicit `fma`, which the compiler never emits (`Math.fma` is Java code), and the rounding operations are exact at every level.
- Cranelift 0.138.1's `x86-64-v3` preset omits `has_avx`, and without that flag Cranelift emits no VEX encoding at all, so the preset gave the same code as v2. True v3 needs `has_avx` enabled by hand; with it, native and v3 gave identical `.text` and data.
- A differential test decodes every compiled method of a default build (71,873 instructions, none VEX) and of a native build (326 VEX on an AVX host), and checks the record's line. It fails when the default is switched and when the record and the code disagree.

On aarch64 (issue 483), against a build with host detection:

- The code of 42 benchmark programs is the same bytes, and so are 537 of 549 fixtures. The other 12 differ in one instruction, a `double` constant loaded through a half-precision register, which an ARMv8.0 CPU does not have.
- The test of the level reads only the methods the compiler generates. The runtime needs no test of its own. On Linux, Rust builds it for `aarch64-unknown-linux-gnu` with nothing beyond `neon`, which is plain ARMv8.0. On macOS, its target is the M1, which is the oldest Mac that a binary has to run on.

## Given up

- AVX, BMI and FMA-capable code by default. None of the ten programs gained from them.
- x86-64-v1 (SSE2 only) was not measured. Without SSE4.1, `floor`, `ceil` and `rint` become library calls. A CPU older than about 2009 cannot run a default binary.

## What would reopen it

- A measured program gaining from AVX or BMI, or Cranelift starting to use wider vectors: then v3 with `has_avx` is worth measuring as the default.
