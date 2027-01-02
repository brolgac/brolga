# 0294: A saving in compile time is kept when no measured program pays for it

- Status: adopted
- Date: 2027-01-01
- Issue: #1309

## Decision

Seventeen ways to make the compiler do less work were built and measured one at a time. A change stayed when it saved at least 0.3% of the compiler's instructions on one of four programs and cost nothing on the other three. Eleven stayed and six were left out.

Together the eleven save 5.2% to 5.5%. The compiler no longer works out the same facts twice: it reuses what it knows about blocks, calls and class members, and copies fewer lists. The programs it builds are the same byte for byte.

## Measured

Linux x86-64, performance cores of an Intel Core i9-13900HX. Instructions are the lowest of three builds. Build time and peak memory are medians of six.

| Program | Instructions | Build time | Peak memory |
| --- | ---: | ---: | ---: |
| hello | -5.27% | -4.6% | -3.3% |
| exp4j | -5.46% | -8.5% | -2.4% |
| nbody-1 | -5.23% | -5.6% | -1.7% |
| snakeyaml | -5.37% | -4.7% | -0.9% |

The bytes were compared for these four programs and twenty fixtures, with the Java optimizer on and off, and with one and four threads.

## Left out

Change in instructions against the compiler without the attempt:

| Attempt | hello | exp4j | nbody-1 | snakeyaml |
| --- | ---: | ---: | ---: | ---: |
| Look for a call's possible receivers among the subtypes instead of among the classes that are created | +0.09% | -0.01% | +0.30% | -1.12% |
| Keep the body and the position of each class member in one table, with fields found by name | -0.89% | -0.23% | -0.04% | +0.19% |
| The same, with room reserved for all members | -1.11% | -0.31% | -0.08% | +0.19% |
| A table of field positions of its own, also by name | -0.85% | -0.26% | -0.03% | +0.19% |
| Reuse the class numbers of the metadata for the type tables | -0.31% | -0.07% | +0.06% | -0.16% |
| Remember which local slots have a single writer | -0.06% | -0.16% | -0.10% | -0.09% |

Finding a field by its operation instead of its name gives the gain of the second to fourth rows without their cost, so that form stayed.

## What is given up

snakeyaml could be built with another 1.1% fewer instructions through the first attempt.

## What would reopen it

- The first attempt: a way to intersect both sets without making a list for each call.
- The type tables and the local slots: a profile in which they take more time than now.
