# 0293: A comparison kept as a boolean stays a choice between 1 and 0

- Status: dropped
- Date: 2027-01-01
- Issue: #1199

## Decision

For `boolean b = x < y`, the compiler asks for "1 if the comparison holds, else 0". The idea was to use the result of the comparison itself, which is already 1 or 0. It was built, it was correct, and it saved no time. So it isn't taken.

## Why it looked useful

For `float` and `double`, the machine code puts 1 in a register, compares, and replaces the 1 by a 0 from memory. The comparison alone needs one step less. A box test written with `&` has four of these for each box, and the code that LLVM makes for that loop runs 2.8 times as fast (#54). This one difference isn't the reason.

For `int` and `long`, Cranelift already makes the short form.

## Measured

Linux x86-64, one performance core of an Intel Core i9-13900HX. The benchmark is `tests/benchmarks/Overlaps.java`, once as it is and once with `&` in place of `&&`. The position of a loop in memory changes its speed, so each version was built with the code at eight positions. Figures are for one box, the cycles as the mean of the eight.

| Loop | Instructions before | With the change | Cycles before | With the change |
| --- | ---: | ---: | ---: | ---: |
| with `&` | 34.0 | 31.0 | 8.75 | 8.78 |
| with `&&` | 20.6 | 20.6 | 9.04 | 9.56 |

- The loop with `&` runs 9% fewer instructions in the same time.
- The loop with `&&` has the same instructions as before. It was slower at six of the eight positions, and the cause wasn't looked for.
- `BenchAblation` and `BenchOrbit` didn't change. Compiling took 0.05% to 0.1% fewer instructions.

## What stays

The fixture `BooleanComparisons` compares every kind of comparison kept as a `boolean` with OpenJDK, with NaN, both zeros and infinities.

## What would reopen it

A program that gets measurably faster with it, or a processor on which the longer form costs time.
