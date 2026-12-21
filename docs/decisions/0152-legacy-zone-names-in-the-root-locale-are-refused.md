# 0152: Legacy zone names in the root locale are refused

- Status: adopted
- Date: 2026-12-17
- Kind of never: not a "never". Use a numeric offset or the `GMT` prefix, a locale with zone names such as `Locale.US`, or a JVM, until root zone-name data exists.

## Decision

With the stock `DateFormatSymbols` of the root locale, a legacy `SimpleDateFormat` parse that would read a time zone name throws `UnsupportedOperationException` and leaves the formatter's zone unchanged. That covers abbreviations such as `PDT`, `EDT` and `EEST`, full names, and `GMT` after a leading blank. `GMT` with no blank before it and the numeric forms keep matching OpenJDK 25. Symbols a caller sets with `setZoneStrings` follow decision 0151's amendment instead. Every other locale is unchanged.

## Context

The root locale has no zone-name table here. The parse fell back to English names and accepted abbreviations where OpenJDK 25 consumes no text, so a program got an offset the JVM would not have given it (#384). With a blank before `GMT`, the JVM's result depends on the formatter's and the default zone, through its root zone-name data, and can be an hour away from the build's.

## Options

| Option | Why not, or why |
| --- | --- |
| Refuse every root zone-name parse | Chosen by the owner. No wrong answer; offsets keep working |
| Ship root zone-name data and match the JVM | Size M, and the owner declined wider locale data for 0.1 |
| Keep accepting English names | The wrong answers stay |

## Evidence

- Before: the root locale accepted abbreviations the JVM rejects in 8 and 24 cases of two probes (decision 0151).
- After, on optimized native builds against OpenJDK 25: 72 of 72 new root-name probes and 60 of 60 earlier ones throw; 40 of 40 `GMT` and numeric cases match the JVM; 35 of 35 zone pairs for the blank-before-`GMT` case refuse with Tokyo and London as the formatter's and the default zone, while the direct form matches.
- 1,421 lines outside stock root symbols are equal to the build before the change. A program with no date code builds to the same bytes.
- `tests/fixtures/RootZone384.java` holds the refusals and the forms that match.

## What is given up

A root-locale parse of a zone name throws, including input the JVM accepts through its own root data. Two `und` lines of `ScriptDateRound3` that parsed `EDT` were removed with the owner's approval.

## What would reopen it

Root zone-name data in the library, or a real program that parses zone names with the root locale.
