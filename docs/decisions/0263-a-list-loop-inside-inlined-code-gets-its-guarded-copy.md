# 0263: A list loop inside inlined code gets its guarded copy

- Status: adopted
- Date: 2026-12-28
- Issue: #1075, extends 0261

## Decision

The compiler makes two copies of a simple counting loop over an array. The program tests once, before the loop, whether every index will be inside the array. If so, it runs a copy without the test in each round. If not, it runs the original.

A loop over a list got no such copy, because `list.get(i)` and `list.size()` were inlined into it and the loop no longer had the simple shape. Now it does, when these hold:

- The array inside the list and the loop's limit are read before the loop and stay the same in it.
- The code that inlining put at the start of the loop is one straight path of at most 32 blocks.

The compiler checks the first condition before it looks at anything else. Most loops fail it, so compiling costs nothing extra. It doesn't assume anything about lists: that a list's size fits its array is tested in the program each time.

## Measured

The game of 0259, on one core, medians of five rounds. Counted is the work that 1,100 more simulated seconds take:

| | Processor cycles | Instructions | Time for all 1,300 s |
| --- | ---: | ---: | ---: |
| before | 56.1 billion | 224.6 billion | 20.2 s |
| with it | 55.6 billion | 211.1 billion | 20.2 s |

So the program makes 6% fewer instructions and takes 0.8% fewer cycles. The time didn't change measurably. Nine more loops of the game have a guarded copy.

Compiling costs nothing extra. Instructions to compile the four programs of the compile-time budget, with the compiler's own code built as one unit:

| Program | Before | With the change |
| --- | ---: | ---: |
| hello world | 1,236,868,466 | 1,236,611,031 |
| snakeyaml | 20,674,938,938 | 20,676,881,759 |
| exp4j | 3,304,408,661 | 3,304,239,371 |
| nbody | 4,904,160,174 | 4,903,817,224 |

In the ordinary release build the same comparison shows 0.8% to 1.2% more. Rust splits the compiler's code differently after each change there, as decision [0034](0034-release-dependencies-one-codegen-unit.md) describes.

Fifteen planted mistakes in the change were all noticed by the tests or by the proof checks.

## Dropped

| Variant | Result in the game |
| --- | --- |
| one null check for a cast and the field read behind it, moved closer together | 1.3% more cycles |
| a test for the most common class before an interface call in a nested loop, with a direct call behind it | 0.7% fewer instructions, but 0.7% more cycles |

## What is given up

- A list whose array or size is read again in each round keeps its tests.

## What would reopen it

- For the direct calls: one test for a whole nested loop instead of one for each call.
