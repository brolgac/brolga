# 0149: JIT code on x86-64 is position independent

- Status: adopted
- Date: 2026-12-16

## Decision

`--run` on x86-64 compiles with `is_pic = true`. A symbol's address is loaded from a slot behind the loading function, so it is right however far apart the JIT's allocations land. Every JIT function goes through one wrapper, which refuses a relocation kind that is not listed as safe at any distance, a symbol reference with an offset, and an allocation too large for its slots and veneers to be reached. aarch64 keeps `is_pic = false` and its single arena.

The change may raise the address space a `--run` program needs by the measured 52 to 112 kB. The limit set before the measurement allowed no growth; the owner accepted this amount afterwards.

## Context

Without position-independent code, a load of a data or function address is a 32-bit displacement. `cranelift-jit` places code and data in separate mappings. When the system puts them more than 2 GiB apart, applying the relocation panics (#287).

## Evidence

- With the placement forced by an instrumented build, the old code panicked for data 3 GiB above or below the code and for an address-taken function 2.5 GiB away. The new code matched the JVM in each case, and every relocation was read back and compared with its symbol's address.
- A code cache replayed at a different distance panicked before the change and passes after it.
- Ten programs, 30 runs in each order: end to end -1.2% to +0.5%, compile -0.5% to -0.3%, peak resident memory at most +0.4%. The limits were 5% for time and 10% for memory.
- Six programs under an address-space limit, bisected to one 4 KiB page: the smallest limit that works rises by 52 to 112 kB, about 0.07%.
- 457 ahead-of-time executables are byte-identical.

No crash was reproduced with natural placement, so the rate in practice is unknown.

## What is given up

A `--run` program under a hard address-space limit within about 120 kB of its smallest working value stops working. The slots are reserved even for loads that end up direct, and only a change inside `cranelift-jit` would avoid that.

Two other fixes were considered and not measured. One arena for code and data reserves its whole size up front. Absolute 64-bit addresses make each address load longer. Both were expected to need more address space as well.

No aarch64 run was made. The only change there is the wrapper.

## What would reopen it

A program whose address-space limit this growth breaks, a `cranelift-jit` release that reserves slots only for the loads that use them, or an upgrade that brings a relocation kind the wrapper refuses.
