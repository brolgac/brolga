# 0252: `@NoAllocation` is a promise about the Java heap, judged before the optimizer

- Status: adopted
- Date: 2026-12-28
- Issue: #380

## Decision

A method or constructor marked `brolga.contract.NoAllocation` stops the build when it, or anything it can call, may put an object on the Java heap. On a JVM the annotation does nothing.

- **The class files' code is judged, before the optimizer runs.** So no build setting changes a verdict, and an object that the optimizer would remove counts.
- **What counts:** objects, arrays, boxes, lambdas that capture, string concatenation, class initializers that may run there, and errors that the program makes itself.
- **What doesn't count:** exceptions that leave the marked method and the building of their messages, errors that the runtime makes itself, string constants, memory of C code and of the runtime, and what a thread allocates that the method started.
- **An unknown refuses.** A call target that isn't known, or a runtime routine that isn't in the table, counts as allocating.
- **Each mark is judged alone, within bounds.** A class is followed for 8 calls from where it was fixed, and a method is looked at in at most 32 contexts. A bound that is reached can only refuse more.
- **Every mark is listed by `--check`,** also one that nothing reaches. A mark on a method without a body is a finding, and marks aren't inherited.

Later contract annotations are judged by the same walk under the same rules.

## Evidence

Three reviews found twelve ways around the first versions. All of them are repaired. Since then a machine looks for the next one:

- Each build with proof checks tests at run time what the walk took for granted: handlers that it holds for unreachable, and classes that it holds for started.
- `tests/manual/no_allocation_mark_all.py` marks every method of every test program and traps when one that holds allocates. Over 1,227 programs, 543,454 methods held and none allocated. Ten programs reached the time limit, and one doesn't compile by itself.
- `tests/manual/no_allocation_random.py` writes programs with marks and compares.
- Each of the twelve repairs was taken out again. A machine noticed eleven. The twelfth, about the name of the annotation, has a test of its own.

The compile time of programs without a mark rises by 0.8 to 1.0% in the release build, and by at most 0.15% in a build with one codegen unit, so most of it is where the code lies. A hundred marks in a program of 200 methods cost another 1.7% (instructions, one performance core).

## What is given up

- Methods that the optimizer would have made free of allocation.
- A mark that holds only when a class was initialized before.
- A mark that catches exceptions, or that calls in a `finally` or `synchronized` block something that may throw, is often refused although it wouldn't allocate.

## What would reopen it

Real programs that are refused mainly for one of these reasons.
