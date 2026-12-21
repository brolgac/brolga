# 0063: An empty dispatch table entry throws the JVM's linkage error; a library gap is a finding

- Status: adopted
- Date: 2026-12-08

## Decision

Class files compiled separately can disagree: a class can lack a method its interface or superclass now declares, inherit two conflicting defaults, or select a method that is not public. `javac` never produces this from one consistent compile, but the compiler accepts such input.

1. Every vtable and itable entry of a concrete class holds a method or a stub. The stub throws what the JVM throws: `AbstractMethodError`, `IncompatibleClassChangeError` for conflicting defaults, or `IllegalAccessError` when an interface call selects a method that is not public (checked before abstractness). Codegen panics on an entry with neither.
2. No path allocates a class that is abstract at link time. Bytecode `new` and a constructor reference throw `InstantiationError` at each execution, before any class initialization.
3. Where the JDK's library could change the answer, the build stops with a finding and builds nothing: `MissingImplementation` when a library supertype that declares methods, or a member of the JDK's `Object` that the bundled `Object` lacks, could fill the entry; `AbstractLibraryClass` for `new` of a library class that is abstract in the bundled library; `UnresolvedMethod` when a table entry selects a native method with no body.
4. Calls resolved to a package-private method use a slot that no public, protected or interface method has reached (`VTableEntry::open`). An interface method shares a class method's slot only when that slot is open.

## Evidence

- Before the change, a call through an empty entry jumped to address 0 (issue 56), and an interface call could run a package-private method the JVM refuses.
- Staged fixtures `EmptySlots` and `SlotSelection` (three stages) match OpenJDK 25.0.5.1 byte for byte in all modes and under `unopt` and `notrap`; nine check-mode tests cover the findings. Planting the old slot-sharing rule back fails `SlotSelection` with wrong output.
- Two read-only reviews by a second model found seven and then three defects; each was reproduced before it was fixed. The second review traced the slot rule through three-class chains across two packages and found it consistent with JVMS 5.4.5 and with class hierarchy analysis.
- Programs with no empty entry are unchanged: `Hello`, `InterfacesAndItables`, `BenchOrbit` and `StreamBench` are byte-identical to main. Compile budget +0.0% to +0.2%.
- The walk that orders a conflict message visits each type once; a 60-level lattice in a unit test finishes at once where the earlier walk did not finish in 30 s.

## What is given up

- A program built against a patched or newer JDK library can be refused where the JVM would run it (`AbstractLibraryClass`, `MissingImplementation`). Refusing was chosen over a stub that silently changes behaviour.
- An unbound native method is a finding at the call that can reach it; the JVM throws `UnsatisfiedLinkError` only when it is called.
- HotSpot drops `IllegalAccessError`'s message after the same method resolved successfully in the calling class. Ours always gives the message.
- A constructor reference to a class that became an interface is a build finding; the JVM throws `IncompatibleClassChangeError` when the site links.
- A `javac` visibility bridge whose `invokespecial` target lost its method is an `UnresolvedMethod` finding; the JVM resolves it to `Object`'s method.
- Access checking for ordinary calls is still left to `javac`.

## What would reopen it

- A real build setup (not a staged test) that hits `MissingImplementation` or `AbstractLibraryClass` on a program the JVM runs.
- A crash through a dispatch table in any program: the panic in codegen should make that impossible, so it would mean a table path this record does not cover.
