# 0109: Final sigma follows the JVM for supplementary code points, position quirk included

- Status: superseded by 0113
- Date: 2026-12-12

## Decision

When `String.toLowerCase` decides whether a capital sigma is final, a supplementary code point beside it is classified as the JVM classifies it, not as Unicode's Final_Sigma rule does:

- No supplementary code point is skipped as case-ignorable.
- A supplementary uppercase, lowercase or titlecase letter is cased. Before the sigma it is cased only when it starts the string.
- Every other supplementary code point ends the search.

BMP code points keep the Unicode reading (Case_Ignorable and Cased). Where the JVM differs from Unicode on those is issue 231 and is not decided here.

## Context

Issue 204: with a supplementary mark between a cased letter and `Σ`, the JVM gave `σ` and the library gave `ς`. The library followed Unicode; the JVM does not, for supplementary code points.

## Evidence

- `tests/probes/FinalSigmaContext.java` on JDK 25.0.5.1 checks the rule above on every supplementary code point in eight contexts: 8,388,608 strings, no mismatch. The contributor ran it; the differential test below repeats the comparison on every verify.
- `FinalSigmaSupplementary` (differential, every mode) covers every assigned supplementary code point in ten contexts, and twelve strings with lone surrogates. It and `LocaleCaseMapping`, whose exhaustive part now includes `Σ`, fail on the old runtime.
- The rule was read from what the JVM prints. Nobody opened the JDK's source, and the mechanism behind the position effect is not known.

## What is given up

The position effect looks like a JVM defect, and the library now reproduces it. A program that relies on Unicode's rule for supplementary text gets the JVM's answer instead. Principle 7 makes the JVM the oracle, and the cost here is one category lookup and one index comparison.

## What would reopen it

A JDK release that changes this behaviour. The differential test fails on that JDK, which is how it will be noticed.
