# 0093: A lambda whose interface fails to initialize throws the initializer's error, not `InternalError`

- Status: declined (matching the JVM here)
- Date: 2026-12-11

## Decision

When a lambda's functional interface has a static initializer that fails, compiled code throws `ExceptionInInitializerError` at the first evaluation and `NoClassDefFoundError` after it, as for any other class (JLS 12.4.2). The JVM throws `InternalError` each time, from its linkage of the `invokedynamic` call site. That is not copied.

## Context

A lambda here is a class the compiler makes at build time, and evaluating it initializes that class by the ordinary rule. There is no call-site linkage step at run time to fail.

## Evidence

Probe `tests/status/LambdaLinkFailure.java` on OpenJDK 25: one lambda instruction, run three times, gives `InternalError` three times; the compiled program gives `ExceptionInInitializerError`, then `NoClassDefFoundError` twice. The case needs an interface with a failing static initializer that is first reached through a lambda. No corpus program has one. Reasoning beyond the probe: `InternalError` reports a state of the JVM's linker, which this compiler does not have.

## Consequences

- The "Class initialization" status row shows the difference in its note and is `supported`; the probe stays in `tests/status/` and is no longer a gap probe.
- A program that catches `InternalError` around such a lambda behaves differently. Use a JVM for that.

## What would reopen it

A real program that depends on the error class.
