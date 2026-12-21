# 0103: Declared class names come from `InnerClasses`, and a program carries them only when it asks

- Status: adopted
- Date: 2026-12-12

## Decision

A class's simple and canonical names are read from its own `InnerClasses` entries when it is compiled, never guessed from the binary name by splitting at a dollar sign. The compiler writes them after the binary name in a class's name data, and sets `CLASS_FLAG_DECLARED_NAMES` in the class record, only when the program contains a call of `Class.getSimpleName` or `Class.getCanonicalName`. Those two methods are private Java helpers with no `Class` vtable slot. A record's `toString` takes its name from the same entries at compile time.

## Context

Issue 202: `record Price$USD(int cents) {}` printed as `USD[cents=7]`, and `getSimpleName` returned `USD`, because the lifter and the runtime both split the binary name at its last dollar sign. A dollar sign is legal in an identifier, so the binary name alone cannot tell a nested class from a top-level one (JLS 13.1; the `InnerClasses` attribute, JVMS 4.7.6, is what records the declared name).

## Evidence

- The fixture failed on `main` in the JIT and in both ahead-of-time configurations and matches the JVM now.
- Compile budget against the same `main`: hello -2.3%, gateway +0.3%, exp4j -1.3%, nbody-1 +3.6%. A test holds that a program calling neither method carries no names.
- The change tier ran every part and passed.

## What is given up

- The name data of a program that calls either method grows by the declared names of every class it keeps.
- A class file whose `InnerClasses` attribute was stripped by a tool reports names as a top-level class would.

## What would reopen it

Reflection that needs declared names for every class regardless of what the program calls, or a measured cost of the conditional layout in the runtime.
