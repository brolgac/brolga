# 0261: Comparisons that a branch has answered are not made again

- Status: adopted
- Date: 2026-12-28
- Issue: #1075, extends 0259

## Decision

A loop such as `for (int i = 0; i < list.size(); i++) list.get(i)` compares the index with the size twice and with zero once: `list.get` checks what the loop has just tested. After inlining, all of these comparisons stand in one method. Two changes leave out those whose result is certain.

1. **A branch answers later comparisons of the same two values.** Behind `if (i < n)`, the comparison `i < n` is true and `i >= n` is false. The compiler uses that wherever the program can only arrive through that branch.
   - The two values have to be the same results of the same reads. When the list's size is read again after a change, or the counter is changed, nothing is assumed.
   - When the compiler copies a method such as `size()` into a loop, its result gets a second name there. The compiler follows such a name back to the value, so both names count as the same (added 2026-12-29). It does so only where the program can arrive from one place.
   - A comparison with zero is left out when the value is a counter that is never negative: it starts at zero or above, and it only grows by one, behind a test that keeps it below some limit. Until now that limit had to be the length of an array. Any `int` will do, because a number below another `int` can grow by one without overflowing.
   - At most 32 such branches are remembered at a time, so that compiling stays fast.
2. **Two constant decimal numbers are compared while compiling.** `Math.clamp(x, 0.0, 1.0)` checks that its limits are in order. With fixed limits, the answer is known.

The comparison stays in the program's internal form with its answer attached. A build with proof checks still makes the comparison and ends the program if the answer was wrong.

## Measured

The game of 0259, 1,300 simulated seconds on one core, medians of five rounds:

| | Processor 1 | Processor 2 | Instructions, processor 2 |
| --- | ---: | ---: | ---: |
| before | 12.83 s | 20.79 s | 321.5 billion |
| with change 2 only | not measured | 20.45 s | 317.4 billion |
| with both | 12.54 s | 20.20 s | 309.8 billion |
| OpenJDK 25 | 11.62 s | 19.20 s | 197.5 billion |

Following second names was measured on 2026-12-29, together with decision [0263](0263-a-list-loop-inside-inlined-code-gets-its-guarded-copy.md), which had changed the same loops in between. The instructions are from one run on processor 2, the times are medians of three rounds on processor 1:

| | Processor 1 | Instructions, processor 2 |
| --- | ---: | ---: |
| with 0263 | 11.57 s | 291.9 billion |
| and second names followed | 10.95 s | 280.5 billion |

Compiling takes between 0.15% fewer and 0.11% more instructions: hello world 0.13% fewer, exp4j 0.15% fewer, snakeyaml 0.10% more and nbody 0.11% more.

## Dropped

| Variant | Result |
| --- | --- |
| up to 800 operations instead of 400 can be inlined into one method | the game takes 3.4% fewer instructions, but snakeyaml takes 6.6% more to compile |
| the same only for methods that a loop of the program calls | the game takes 3.1% fewer, snakeyaml 0.6% more to compile |
| one null check for a cast and the field read behind it | the game takes 0.1% fewer instructions |

## What is given up

- A list's `get` still checks its index against the array inside the list. The compiler doesn't know that a list's size is never larger than that array.
- A method that reads no array with a check isn't looked at, so its comparisons all stay. That keeps compiling fast.

## What would reopen it

- A way to inline more into the methods of a hot loop that costs each program of the compile-time budget less than 0.5%.
