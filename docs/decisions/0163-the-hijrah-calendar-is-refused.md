# 0163: The Hijrah calendar is refused at build time

- Status: declined
- Date: 2026-12-19
- Kind: use a JVM
- Amends: decision 0059

## Decision

`java.time.chrono.HijrahDate`, `HijrahChronology` and `HijrahEra` are not in the library. A program that names one does not build, and the finding names the missing class.

A calendar can also be looked up by a name the compiler cannot see, so the lookups refuse at run time:

- `Chronology.of` for `Hijrah`, `Hijrah-umalqura`, `islamic` and `islamic-umalqura` throws `UnsupportedOperationException` with the message "This build does not have the Hijrah calendar". `Chronology.ofLocale` does the same for a locale whose `ca` extension is `islamic-umalqura`.
- `Chronology.getAvailableChronologies()` omits the calendar.

These are the only names that reach it on OpenJDK 25. A probe tried 41 identifiers, 20 `ca` extensions and every locale from `Locale.getAvailableLocales()`.

A program's own chronology that reports the calendar type `islamic-umalqura` keeps its era names and localized patterns.

## Why

- The imported code computed dates by an algorithm, where OpenJDK uses the Umm al-Qura calendar's month lengths. Over the years OpenJDK supports (AH 1300 to 1600), 42,397 of 106,665 days (40%) printed a different date with no error (measured in decision 0059).
- It also accepted years OpenJDK refuses, printed ISO month names, listed an era OpenJDK does not have, and accepted a day past the year's end.
- Decision 0106 holds a release while a program can silently get a wrong answer.
- Nothing in the 40 surveyed libraries needs the calendar (decision 0059).

## Effect on programs

| Program | Before | After |
| --- | --- | --- |
| Hello world | 1,070,432 bytes | the same |
| Prints a `LocalDate` | 3,365,056 bytes | the same |
| Formats a date by pattern | 4,141,024 bytes | 3,952,464 bytes |

## What is given up

A program that needs Hijrah dates runs on a JVM, or brings its own `Chronology` under another identifier.

## What would reopen it

A program or a surveyed library that needs Umm al-Qura dates, together with a source for the month lengths whose licence allows importing it. The tests would compare every day of AH 1300 to 1600 with OpenJDK.
