# 0003: Features that break the closed world are not planned

- Status: declined; superseded in part by [0154](0154-reflective-member-access-is-not-planned.md) (reflective access to members, which this record left to be decided later)
- Date: 2026-12-04

## Decision

The compiler assumes it sees every class, method and field write of the program. Features that cannot work under that assumption, or that describe a JVM that is not there, are not planned. Anything in a user's program that needs one becomes a structured finding at build time.

## Context

The closed world is what lets the compiler prove facts a JVM must guess: which classes exist, whether a call has one target, whether a field is written again (design principle 4).

## Evidence

Reasoning from the design, per feature:

| Feature | Reason |
| --- | --- |
| Loading classes at run time, agents, instrumentation, run-time bytecode generation | A compiled program contains no bytecode interpreter |
| Arbitrary `invokedynamic` bootstrap methods | The ones `javac` emits are supported; any other would need run-time linkage |
| `sun.misc.Unsafe` and JDK internals | No stable contract |
| JMX and `java.lang.management` | They describe a JVM |
| Java serialization | Needs deep reflection, and is a known security hazard |
| `SecurityManager`, finalization, `Thread.stop`/`suspend`/`resume` | Disabled, deprecated for removal, or removed in the JDK |
| `jsr` and `ret` | Only class files older than Java 6; the input is `javac` 25 output |
| AWT, Swing, `java.desktop` | Very large and far from a command-line or server program |

Decided later and not refused: reflection for members known at compile time or listed in configuration, dynamic proxies generated at build time, JNI, `ServiceLoader` from the classpath's provider files.

## Consequences

Libraries built on run-time bytecode generation or deep reflection do not compile. On the gateway survey, 69% of classes depend on such libraries.

## What would reopen it

A specific feature with a build-time form that keeps the closed world (as `ServiceLoader` has) gets its own record.
