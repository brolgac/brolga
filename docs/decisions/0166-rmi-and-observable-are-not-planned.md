# 0166: RMI and Observable are not planned

- Status: declined
- Date: 2026-12-20
- Kinds: use a JVM for RMI; use a program-defined listener interface for Observable

## Decision

The library will not add `java.rmi` or `java.util.Observable` and `Observer`. A build that reaches them explains the absence and names the replacement.

## Evidence and reason

RMI requires remote objects, registries and stubs that do not fit this compiler's closed-world native program. `tests/status/Rmi.java` still fails to build. A program that needs RMI runs on a JVM.

The [JDK 25 API documentation](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/util/Observable.html) marks `Observable` deprecated since 9 and says exactly: “This class and the `Observer` interface have been deprecated.” It describes the event model as limited, with unspecified notification order. `tests/status/Observable.java` still fails to build. A program can define a listener interface for its own events; `ExplanationReplacements` compiles and runs that replacement on both runtimes.

## What is given up

Programs using RMI or the deprecated observable API cannot build unchanged here. A program-defined listener does not preserve `Observable`'s API.

## What would reopen it

For RMI, a concrete native use with bounded stubs and a viable closed-world design. For `Observable`, evidence that a program-defined listener cannot serve an important program that needs the old API.
