# 0251: A composed comparator gets a copy of the sort, chosen by a test at run time

- Status: adopted
- Date: 2026-12-27
- Issue: #903

## Decision

`Arrays.sort(T[], Comparator)`, where every sort of the library by a comparator ends, is copied for up to four shapes of comparators. A shape is the class of the comparator and of the callbacks it holds, as in `comparingLong(f).reversed().thenComparing(g)`. Each call of the sort first tests the classes and then runs the copy that matches, or the method itself. In a copy every call of a callback is direct and can be inlined.

The shapes come from the places in the program that create such comparators. They are guesses: a wrong one costs a test and a copy that never runs.

Only classes that the compiler made for lambdas take part. The front end records which they are, because a program can give a class of its own any name. Every build that makes a copy checks that each such class is final and that a captured value is written once, before anything else can see the object. A build with proof checks also checks a captured callback's class each time a copy reads it.

A copy reports no performance finding, because the method it was made from does.

## Context

Every sort shares one method, so a comparison goes through one interface call for each part of the comparator. Decision 0241 dropped an earlier pass that followed the class of a callback through arguments and fields. It cost every program 7% of its build and brought composed comparators nothing. Its condition for another try was at least 5% for two composed comparators and at most 0.5% for the build of Hello World.

## Evidence

User instructions, x86-64 on an i9-13900HX, release compilers with and without the pass, output checked against the JVM.

| Program | Run | Build | Size |
| --- | ---: | ---: | ---: |
| Two composed comparators | −57.5% | +6.7% | +12 KB |
| Ten of them, four get copies | −19.0% | +11.4% | +24 KB |
| The orders of the HTTP shop, sorted in a stream | −41.8% | +3.1% | +12 KB |
| 2 elements, sorted by a composed comparator | −17.3% | +3.4% | +4 KB |
| 2 elements, by a plain comparator in a program with copies | +4.0% | | |
| 2 elements, by a fifth comparator like the four with copies | +6.2% | | |
| Hello World | 0 | +0.1% | 0 |

A first design followed every comparator through the whole program to give each call of the sort its shape. It missed streams and constants, and a mistake in it would have been a wrong result. It was dropped for the test.

## What is given up

- Up to 6% for a sort of two elements that no copy matches.
- `TreeMap` and `PriorityQueue` compare as before.
- A fifth comparator gets no copy, and the four that do are the first found, not the ones used most.

## What would reopen it

- A measured program that loses more than 5% to sorts without a matching copy.
- A program where the comparisons of a `TreeMap` or a `PriorityQueue` show up as a cost.
