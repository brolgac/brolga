# 0216: A constant regular expression keeps its compiled pattern

- Status: adopted
- Date: 2026-12-24
- Issue: 749

## Decision

A call of `String.matches`, `replaceAll`, `replaceFirst`, `split`, `splitWithDelimiters` or `Pattern.matches` whose pattern is a constant uses a variant that keeps the compiled `Pattern`. A table holds 64 patterns in sets of two, found by the string's identity, and a pattern is used again only while it is in the table. The lifter chooses the variant in every build, so the choice doesn't depend on the optimizer. Every report and stack trace shows the method that the source names, with its line, through `shown_name`.

## Evidence

Measured on one pinned core of an i9-13900HX, before and after.

| Program | Before | After |
| --- | ---: | ---: |
| `String.matches` with a constant pattern | 1,030 ns | 96 ns |
| `split("[,\\s]+")` | 739 ns | 288 ns |
| `replaceAll("\\s+", " ")` | 545 ns | 208 ns |
| Patterns that are not constant | 897 ns | 897 ns |
| 300 constant patterns in turn | 648 ns | 669 ns |

Two other designs were weighed:

- **Keeping every pattern, constant or not.** Built and measured. A program that never uses a pattern again took 3 to 6% more cycles.
- **A hidden static field for each call.** It would hold every pattern until the program ends, and add a field and code for each call.

## What is given up

- A pattern that is not a constant is compiled at each call, also when it is the same one. Keep a `Pattern` instead.
- Constant patterns that do not stay in the table are compiled again, such as three that share a set and are used in turn. A program that goes round 300 of them was 3% slower.

## What would reopen it

A real program that spends its time compiling a pattern that is not a constant.
