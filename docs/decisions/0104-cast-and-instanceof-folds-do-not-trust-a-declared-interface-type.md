# 0104: Cast and `instanceof` folds do not trust a declared interface type

- Status: adopted
- Date: 2026-12-12

## Decision

The optimizer removes a `checkcast` or folds an `instanceof` only from a bound that holds without trusting a declared interface type: a bound a check established, or one the JVM's verifier enforces. A parameter, field or return declared as an interface gives no such bound, because the verifier treats an interface type as `Object` (JVMS 4.10.1.2), so a verifier-valid class file can pass any object there.

## Context

Issue 205, from the review of the optimizer's proofs. Decision 0091 lets the compiler rely on what verification guarantees and nothing more. The folds in `opt/type_check.rs` went further and relied on declared interface types, so a class file that `javac` would not write but the verifier accepts could have a failing cast removed.

## Evidence

- A hand-assembled class file passes an object of the wrong class through an interface-typed parameter and casts it. The compiler before the change removed the cast, and the trap build aborted in the removed check; after the change the program throws `ClassCastException` as the JVM does.
- Cost, before against after: 162 of 164 corpus binaries and 5 of 6 benchmarks are byte-identical. The one that differs, StreamBench, ran in 625.7 ms against 622.7 ms with equal checksums.
- Folds that rested only on a declared interface type were 665 of 28,170 (2.4%) over the measured programs, and 7.2% in the gateway's tests. The gateway slice benchmark was not measured.
- The change tier ran every part on the merged base and passed.

## What is given up

Those folds: a cast or `instanceof` behind an interface-typed value stays in the program unless a check or a verifier-enforced bound covers it.

## What would reopen it

The project accepting only `javac` output as input, or a measured cost on a program that matters.
