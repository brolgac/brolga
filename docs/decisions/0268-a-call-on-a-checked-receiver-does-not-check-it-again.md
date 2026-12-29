# 0268: A call on a receiver that was already checked doesn't check it again

- Status: adopted
- Date: 2026-12-29
- Issue: #1075

## Decision

An interface call such as `list.size()` on a variable of type `List` finds its method in a table of the receiver's class. Two tests come before that: whether the table is long enough, and whether the entry belongs to `List`. They are needed because the JVM lets a program pass any object where an interface is declared.

Often the program has just asked the same question. `rows.get(i)` on a `List<List<Box>>` casts the element to `List`, and the call behind the cast tested it once more. Now the call reads its method without the two tests when the compiler has proven that the receiver has the interface. The test for null stays.

The proof is the one that already removed a separate check in front of the call. A build with proof checks tests it each time the program runs.

## Measured

The game of 0259, 1,300 simulated seconds, one run each:

| | Instructions | Processor cycles |
| --- | ---: | ---: |
| before | 280.5 billion | 73.2 billion |
| with it | 275.9 billion | 72.7 billion |

The game's program file is 12 KB smaller. Instructions to compile the four programs of the compile-time budget change by −0.04% to −0.22%, with the compiler built as one unit.

## What is given up

Nothing in what programs do. A receiver that comes from a field, a parameter or an array without a cast is still tested.

## What would reopen it

A build with proof checks that finds a receiver without the interface.
