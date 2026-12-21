# 0091: The compiler accepts class files that pass JVM verification; anything else is outside the contract

- Status: adopted by the owner on 2026-12-11
- Date: 2026-12-11

## Decision

`brolgac`'s input is class files that a JVM would load and verify (JVMS 4.9 and 4.10). For a class file that fails verification the compiler promises nothing. The preferred outcome is a refusal: a finding that says the JVM refuses the class, or failing that a panic. A build that succeeds and behaves differently from the unverified JVM is a defect worth fixing, but it does not block a release. No bytecode verifier is built.

## Context

The compiler assumes its input came from `javac`. It checks structure through the class-file parser, has a `MalformedDescriptor` finding, refuses redefinition of built-in classes, and verifies the lifted IR. It does not check each instruction's operand types or access rules as the JVM's verifier does. That assumption was never recorded.

## Evidence

The leads triage of 2026-12-11 ran hand-built class files on OpenJDK 25 (`-XX:-BytecodeVerificationRemote`) and on `main` at `957c12b`:

- Several were refused with a finding (a class naming no superclass, a malformed array descriptor).
- Three got through (issue 166): `aconst_null; invokespecial Object.<init>` lost its `NullPointerException`; an interface field without `ACC_STATIC` panicked in escape analysis; a call to an internal library method with the wrong arguments panicked in the IR library.
- All three are files the JVM's verifier rejects. `javac` produces none of them.

Reasoning, not measurement: every tool that emits class files must pass the JVM's verifier to be usable at all, so real inputs satisfy the contract. And a verifier here would not be a security boundary, because a hostile but valid class is compiled to native code that runs with the user's rights.

## Consequences

- A user with a suspect class file is told to load it on a JVM first; the JVM has the real verifier. `INSTALL.md` or the status page says so.
- Issue 166 is hardening after 0.1: each case becomes a refusal where that is cheap. The wrong answer is the one that matters most (principle 8).
- A structural check that refuses more unverifiable input cheaply is welcome. A full type-checking verifier is not planned: use a JVM to verify.
- User classes must not be able to name members of the library's internal packages; that is a real boundary inside this contract and stays a finding.

## What would reopen it

A class file that passes JVM verification and is miscompiled because of this assumption. A real tool whose output the JVM accepts only with verification off. Compiling class files from a party the user does not trust at all becoming a supported use.
