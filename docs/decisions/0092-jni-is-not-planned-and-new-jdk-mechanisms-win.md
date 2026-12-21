# 0092: JNI is not planned; where the JDK has replaced a mechanism, the replacement is the one supported

- Status: adopted by the owner on 2026-12-11
- Date: 2026-12-11

## Decision

The project targets Java 25 and later (design principle 12). Where the JDK has replaced an old mechanism with a new one, the new one is supported and the old one is declined, with the status page naming the replacement.

The first case is native code. A program reaches native code through the foreign function and memory API (`java.lang.foreign`, final since JDK 22). JNI, a program's own `native` methods, is not planned. The status row says: use the foreign function API instead.

## Context

The status page gained sizes and kinds of "never" on 2026-12-11, and JNI was listed as planned, size L. Principle 11 already says native code is reached through the JDK's foreign function API. The open question was existing native bindings, the game libraries above all.

## Evidence

- LWJGL 3.4.0's release notes (read as mirrored copies on 2026-12-11, not the official page) add a backend for downcalls, upcalls and off-heap memory built on the foreign function API, enabled by default on JDK 25 and later, and say the library is fully functional with `--sun-misc-unsafe-memory-access=deny`. Its runtime bindings generator needs the Class-File API and generates classes at run time, which a closed-world compiler cannot do.
- Not verified: whether the 3.4 jars still load JNI stubs beside that backend. Issue 169 runs `--check` over them.
- JEP 472 (JDK 24) prepares to restrict JNI. JEP 454 made the foreign function API final.
- Reasoning: a full `JNIEnv` lets C look up classes, methods and fields by name, which is reflection by another route, plus handles the collector must track. That is the size L, and it breaks the closed world (principle 4). The two technologies share their lower layers: emitting a C call, finding a symbol, and stubs for calls back into Java.

## Consequences

- The JNI row is `not planned`, kind "use this instead", pointing at the foreign function API row (missing, size XL).
- A program's own `native` method stays a finding that stops the build.
- Libraries that bind only through JNI do not build here until they offer a foreign-function backend.
- The same rule decides later cases: `sun.misc.Unsafe` against `java.lang.foreign` and `VarHandle`, finalization against `Cleaner`, and so on.

## What would reopen it

A library the games or serverless target needs that binds only through thin JNI stubs, taking and returning primitives and never calling back through `JNIEnv`. Supporting that subset, with a `JNIEnv` that refuses everything else, is about size M once the foreign function work has built the shared layers. A full `JNIEnv` is reopened only with reflection.
