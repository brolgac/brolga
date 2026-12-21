# 0078: Five JVM behaviours that the documentation leaves open are not matched

- Status: declined
- Date: 2026-12-09

## Decision

A review pass over answers 486 to 521 found five places where the JVM and this library differ and the JDK documentation does not bind either answer. They apply decisions 0068 and 0077 and are left unmatched:

- `Matcher.toMatchResult()` after `usePattern`. The JVM throws `StringIndexOutOfBoundsException`, a failure the documentation does not describe (0077). Ours returns a result whose groups are empty.
- Entries from `IdentityHashMap.entrySet().stream()`. The JVM's stream hands out entries that compare by content, unlike the entries from its own iterator. Ours compare by identity on both paths.
- `addAll` of an empty collection on the `values()` view of a reversed `LinkedHashMap` or `TreeMap`. The JVM throws and ours returns `false`. `Collection` lets an unsupported `addAll` of nothing do either.
- `trySplit` on an `IntStream` pipeline spliterator that reports `SUBSIZED`. The JVM splits and ours returns `null`, which `Spliterator` always allows.
- `toArray` over a spliterator whose `getExactSizeIfKnown` is wrong. The JVM throws `IllegalStateException` and ours returns the elements. The spliterator has broken its contract, so no result is promised.

## Evidence

- Probes on OpenJDK 25, run on the JVM and on our build on `fdf47cc`: `514usepattern`, `489identity`, `508views`, program `519-2` and `520partial`, with both outputs in the triage report for answers 486 to 521.
- The same pass matched the JVM wherever the documentation or a plain repeatable value decided the case: 14 defects were fixed, with rows in the fixtures `IoText`, `TextFormats`, `UtilContracts`, `LoggingBasics` and `RegexSemantics`.
- No OpenJDK source was read.

## What is given up

- A program that depends on one of the five behaviours runs differently here.
- None of the five has a fixture row, because a fixture's expected output is the JVM's.

## What would reopen it

- A reported program or surveyed library that depends on one of them.
- Parallel streams, which would make `trySplit` on a pipeline spliterator matter for speed.
