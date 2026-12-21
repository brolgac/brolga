# 0034: Release builds compile dependencies as one codegen unit; the compiler crate keeps sixteen

- Status: adopted, with one part declined
- Date: 2026-12-06

## Decision

- Adopted: `[profile.release.package."*"] codegen-units = 1`. The runtime's dependencies `libc` and `libm` keep the default, so the runtime archive is built as before.
- Declined for now: one codegen unit for `brolgac` and `brolga-frontend`.
- Not adopted: `libm` as one unit. It changes five math functions in compiled programs and would need its own run-time measurement.

## Evidence

- Instructions retired by the release compiler on the reference machine: hello −3.4%, gateway −4.2%, exp4j −4.1%, nbody-1 −4.5%. The budget file was re-recorded with this change.
- Generated code is the same function for function on the four budget programs (disassembly with addresses and symbol hashes masked). Whole files cannot be byte-identical across any profile change, because cargo's metadata hash for the runtime covers the profile and renames its symbols.
- A rebuild after an edit to the compiler: 11.2 s against 11.3 s.
- The budget moved +0.4% to +0.5% at `ec1fdc2` with no change in the compiler's work: rustc split the compiler crate into its sixteen units differently, and helpers in passes that merge never touched were inlined differently. With one unit for the compiler crate the same two commits differ by +0.01%.
- One unit for the compiler crate: rebuild after an edit 11.3 s to 36.4 s; a further −0.9% on hello.

## Given up

- A clean release build takes about 35 s longer (49 to 84 s). In `just verify` the release part went from about 76 s to 152 s on a 32-core machine; the run's total went from about 250 s to 271 s.
- The budget still drifts with rustc's partitioning of the compiler crate: any edit to it can move the entries by about half a percent either way, independent of the edit's own work. A budget change of that size on an edit that adds no work is this, until shown otherwise with a one-unit build.

## What would reopen it

- A budget failure, or a measured change, traced to partitioning again.
- Rebuild time ceasing to matter, or clean builds becoming frequent enough that the 35 s does.
- A dependency's single unit found to change generated code.
