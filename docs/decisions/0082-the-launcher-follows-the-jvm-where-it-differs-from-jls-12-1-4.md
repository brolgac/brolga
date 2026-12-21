# 0082: The program's `main` is chosen as the JDK 25 launcher chooses it, also where that differs from JLS 12.1.4

- Status: adopted
- Date: 2026-12-10

## Decision

A program starts at the `main` that the JDK 25 launcher would run (issue 123): a `void main(String[])` is preferred to a `void main()`, static or instance, declared or inherited, private excluded. An instance `main` runs on an object made with the class's constructor without parameters. A `static void main(String[])` is called directly, as before; every other shape goes through a synthesized `<launch>` method on the launched class, which a stack trace does not show.

In three cases the JVM differs from a reading of JLS 12.1.4, and the compiler follows the JVM, because the JVM is the oracle of every differential test (principle 7):

| Case | JLS reading | JVM, and here |
| --- | --- | --- |
| Package-private `main` of a superclass in another package | Not inherited, so no candidate | Runs it |
| The only constructor is `A(int... n)` | `new A()` is legal | Refused |
| The constructor without parameters is private | `new A()` is legal inside `A` | Refused |

A class the launcher refuses is a compile error that says why (no candidate, abstract class, no usable constructor). The JVM reports each before any static initializer runs, so nothing observable is lost by refusing at build time.

## Evidence

- Every case probed on JDK 25.0.5.1 (17 launch shapes, nine refusals), held by `every_kind_of_main_launches_as_on_the_jvm` and `a_class_with_no_launchable_main_says_why`, in all three build configurations.
- Classic programs: the old and new compilers give byte-identical binaries for three programs on the same library.
- `java.lang.IO` is TeaVM's, with `readln` added; its charset and stream are settled at the first call, as probes show.

## What is given up

- A program written to the JLS reading in one of the three cases behaves as on the JVM, not as the JLS reads.
- A `native` `main`, and an abstract `main` reached after separate compilation, are compile errors here and run-time errors on the JVM. Neither was probed.
- The preferred candidate is the only one tried; there is no fallback from an uncallable `main(String[])` to a callable `main()`. The JVM does the same.

## What would reopen it

A later JDK whose launcher changes any of the three cases, or a JLS erratum: probe again and follow the launcher of the targeted release.
