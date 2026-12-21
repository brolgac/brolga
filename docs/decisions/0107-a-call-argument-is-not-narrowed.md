# 0107: A call argument is not narrowed to its declared type

- Status: adopted
- Date: 2026-12-12

## Decision

The lifter passes a `boolean`, `byte`, `char` or `short` argument to a call as the whole `int` the caller pushed. It narrows at `putfield`, at a store to a static field, at a return and at an array store (decision 0091's follow-up, issue 211), and nowhere else. The optimizer may not assume that a parameter of a narrow type holds a value in that type's range.

## Context

The verifier accepts a class file that pushes any `int` where a narrow type is declared. `javac` never writes one. A review of the lifter asked whether the JVM narrows such a value at a call, as it does at a field store (issue 215).

## Evidence

A probe patched a `javac` class with `java.lang.classfile` so that each caller pushed `511`, `0x1FFFF` or `2` in place of `0`, and ran it on OpenJDK 25.

- Static, virtual and interface calls, and a lambda's captured argument: the callee saw the whole value (`511`, `131071`, `131071`, and `1` for the `boolean`).
- `putfield`: narrowed (`byte` 511 to -1, `char` -1 to 65535, `short` 65537 to 1, `boolean` 2 to false).
- A callee that compares its parameter with its type's range (`byte > 127`, `char < 0`, `short > 32767`) saw the comparison succeed.
- The output was the same under default flags over 200,000 iterations, under `-Xint` and under `-Xverify:all`. The lambda case ran under default flags only.

The differential test `language::a_call_argument_is_not_narrowed_and_a_putfield_is` runs the same cases in the JIT, unoptimized and optimized builds, and all three match the JVM. No compiler change was needed. `invokespecial` is not covered.

## What is given up

A range fact about narrow parameters. The optimizer has no value-range analysis today, so nothing is lost now; a later one must take a parameter's range from its callers or from `javac`-only input, not from its declared type.

## What would reopen it

A JDK that narrows at a call, or a measured gain from parameter ranges large enough to pay for proving them from callers.
