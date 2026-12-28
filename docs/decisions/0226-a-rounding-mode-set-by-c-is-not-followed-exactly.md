# 0226: A rounding mode set by C is not followed exactly

- Status: declined
- Date: 2026-12-25
- Issues: 642, 643

## Decision

Arithmetic may be reused across a call to C that changes the rounding mode, and `Math.fma` of doubles keeps its Java body, which is exact only while rounding to nearest. Use instead: C code that changes the mode restores it before it returns.

## Evidence

- OpenJDK 25 computes `1.0/3.0` again after a C function has called `fesetround(FE_UPWARD)`, and prints another last digit. Here the first value is reused. The Java specification defines these operations as rounding to nearest, and says that the virtual machine offers no way to change it.
- `Math.fma` against OpenJDK 25 on x86-64, 20,000 triples of each kind in each mode: no difference to nearest, and none for ordinary values in the other modes. Where `c` nearly cancels the product, 1 to 2% differ, by up to 128 units in the last place. Where the result is tiny, half differ by one.

## What is given up

- The same digits as OpenJDK in a program whose C code leaves another rounding mode behind.

## What would reopen it

- A real program that needs it.
- A Cranelift setting that treats floating-point operations as depending on the mode.
