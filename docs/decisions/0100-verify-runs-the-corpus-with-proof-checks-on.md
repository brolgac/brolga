# 0100: `just verify` runs the corpus with the optimizer's proof checks on

- Status: adopted
- Date: 2026-12-11

## Decision

The corpus run in `just verify` compiles every program with `--trap-proofs`, in one pass. A check the optimizer removed is then re-tested at run time and aborts when the fact behind it was wrong. The corpus is no longer built with proofs trusted.

In the same change, an erased class-initialization guard leaves a check in a trap build (`java.init_class_check`), so a wrong readiness fact aborts at the use and names the class.

## Context

A review of the optimizer's proofs found that the corpus, the largest body of code not written for this project, ran with every proof trusted. A wrong proof showed there only if it changed output. The same review found a miscompile that a Java 8 jar would hit (issue 191), which is the kind of defect the corpus should catch.

## Evidence

- Six corpus runs on a build host, three plain and three trapped, all match the baseline. Warm wall time is 37.9 s plain and 40.8 s trapped, 3 s or 8% more.
- `erased_class_initialization_guard_aborts_and_names_the_class` builds one fixture three ways with a deliberately wrong readiness fact; the abort assertion fails when the check's emission is disabled.
- The dispatch trap cannot check method selection, because it uses the same selection function as the vtables. The `ProofChecks` documentation now says so; differential tests against the JVM are what cover selection.

## What is given up

- About 3 s of `corpus-run` in each full verify.
- A miscompile that only a trusted build shows is no longer found by the corpus. The `notrap` part of verify builds a fixed sample of differential tests with proofs trusted, and `just build-configs` builds all of them.
- The cast and `instanceof` folds still trust interface static types, which javac guarantees and the verifier does not. That is open as issue 205.

## What would reopen it

A corpus program that fails only when proofs are trusted, or the added time growing past a few percent of the verify total. A second, trusted corpus pass is then the answer.
