# 0055: The unmerged regalloc2 fix for in-loop spills is not carried

- Status: declined
- Date: 2026-12-07

## Decision

The compiler keeps the released regalloc2 (0.15.4). The open upstream change `bytecodealliance/regalloc2#272` ("Avoid trimming spill ranges into deeper loops"), which fixes issue #271, is not applied through `[patch.crates-io]` or a vendored copy.

## Evidence

Measured on the build machine at main `e4ab4f7`, patch head `3fe7262`, 15 added lines in `src/ion/process.rs`, applied to 0.15.4 without adaptation. Method: the benchmark set's own (`scripts/native_image_compare.py`), stock, patched, stock again in one session, output checksums equal.

- **It removes the spill.** `orbit` goes from 1827 ms to 1430 ms, the time of the spill-free control `orbit-static`. A 19-line Cranelift reproducer runs 4.00 times faster (1.058 s to 0.264 s); its loop loses a store and a reload of a floating-point register.
- **One program gets slower.** `fannkuchredux` is 4.2% slower with 4.0% more instructions: two extra moves in its innermost loop. The other nine programs move by less than 2%.
- **Unmeasured:** the regex engine's main loop gains 88 stack moves under the patch; no benchmark stresses it.
- Compile budget: +0.1% to +0.2%. `check_mode` (28) and `differential` (247) pass, also with regalloc2's checker on.
- The patch has not had the fuzz run its maintainer asked for. A 20-minute pilot of that fuzz target from an empty corpus never executed the patch's two `break` statements; 500 random 2,048-byte inputs reached them 5 times and once.

## What is given up

About 22% on `orbit` and on any loop where a value live across a call after the loop is spilled inside it. `orbit` stays 1.28 times slower than Native Image until a release carries a fix.

## What would reopen it

- A regalloc2 release that contains a fix for #271: upgrade, and measure `orbit`, `fannkuchredux` and the regex battery again.
- A second corpus or benchmark program losing 10% or more to the same spill.
