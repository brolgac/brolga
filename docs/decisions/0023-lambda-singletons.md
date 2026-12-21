# 0023: A lambda that captures nothing is one object per site

- Status: adopted
- Date: 2026-12-06

## Decision

A lambda or method reference that captures nothing evaluates to the same object every time its site runs. Its synthesized class holds that object in a static field, which the class's own initializer fills, and the site reads the field. Capturing lambdas and bound method references allocate on each evaluation, as before.

## Context

JLS 15.27.4 and 15.13.3 leave identity open: an evaluation yields "either a new instance or an existing instance". The JVM is our oracle for output, and a probe on OpenJDK 25 (default flags and `-Xint` agree) shows it shares one object per site for non-capturing lambdas, unbound and constructor references, serializable and marker-interface lambdas, and gives a fresh object for capturing lambdas and bound references. We allocated at every evaluation, so `==` across evaluations printed `false` where the JVM prints `true`.

## Evidence

- `tests/fixtures/LambdaIdentity.java` (16 cases) and `LambdaInterfaceInit.java` match the JVM with the optimizer on and off and with proof traps. The cases include a site reached through two inlined copies of its method, a class whose initializer is in progress or fails after creating a lambda, and a functional interface with its own printing initializer.
- No program of the ten loses a guard, a devirtualized call or an inlined call. The gateway inlines 8 more calls.
- Compile budget: hello +0.3%, gateway +0.7%, exp4j +0.2%, nbody +0.2%.
- Gateway startup, from callgrind: 99 lambda objects are created before `main`, 5,580 instructions and 3,168 bytes. The whole run falls 0.8% in instructions because sites no longer allocate.
- Storage ran 2.2% slower and Havlak 7.0% faster. With addresses masked, both have identical machine code in every function except three that run once at startup, so the change is code placement.

## Consequences

- A new proven fact, the singleton field (`opt/singleton_fields.rs`): a static field whose only store is the first thing its class's initializer does, storing a new object of that class, with no other initializer in the class's closure. A read of it is non-null and has an exact class. The rule reads the IR and does not know about lambdas. `--trap-proofs` checks each marked read (`RemovedCheck::NonnullField`).
- The purity rule admits a read of a singleton field, and the reading class then depends on the field's class. The initializer order has an edge from each host class to its lambda classes, because bytecode never names a synthesized class.
- A lambda whose functional interface has its own initializer is not a singleton field by the rule. Its site still reads the field behind a guard, and the interface initializes at the first evaluation, as on the JVM.
- The `LambdaAllocation` performance finding is removed, because its message is no longer true.
- Given up: scalar replacement of an inlined non-capturing lambda, which now has nothing to replace.

## What would reopen it

- A program whose startup time is hurt by creating these objects before `main`. The remedy would be creating them at first use.
- The JVM changing which sites it shares.
