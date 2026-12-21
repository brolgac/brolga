# 0059: No more work on the non-ISO calendars; their known gaps are a pinned allowance

- Status: declined
- Date: 2026-12-07

## Decision

The four non-ISO calendars `java.time` ships (Japanese, Minguo, Thai Buddhist, Hijrah) stay as they are. The seven known differences from the JVM listed below are not fixed. The status row "Non-ISO chronologies" stays "partial" and names them.

This applies principle 9: the area had taken three rounds of fixes in one day (a Japanese day-of-year fault, era text, and parsing of every non-ISO date) and each review of it found more.

## Why

- The calendars arrived with the ThreeTen import (decision 0051). Nobody chose to build them.
- Nothing surveyed needs them. In `tests/status/demand-coverage.md`, measured over 40 libraries, no calendar member appears among the top missing members inside or outside 0.1 scope. What those libraries lack is `Class.isAssignableFrom`, the atomics, `ConcurrentHashMap`, `Date` and `Calendar`, `ResourceBundle` and `System.Logger`.
- What a user meets first already works and is tested against the JVM: dates and field ranges for Japanese, Minguo and Thai Buddhist, the Japanese era boundaries, era names printed and parsed, and parsing a non-ISO date under each resolver style (fixtures `TimeDates`, `TimeEras`).

## The allowance

Each was run on the JVM and here (`reports/qwen-candidates-2-report.md`, `reports/era-text-report.md`; those folders are not committed, so the observations are repeated):

| Gap | JVM | Here |
| --- | --- | --- |
| `WeekFields` week of week-based year on a Thai Buddhist or Minguo date | `53` | `1` |
| `Chronology.ofLocale` for a locale naming a calendar (`th-TH-u-ca-buddhist`, `ja-JP-u-ca-japanese`) | that calendar | `ISO` (`Locale.forLanguageTag` drops the extension) |
| `HijrahChronology.dateYearDay` with day 400 | throws | returns a date |
| `HijrahChronology.eras()` | `[AH]` | `[BEFORE_AH, AH]` |
| Thai Buddhist date resolving when parsing | resolves | throws for values outside ISO's ranges |
| Hijrah month names | names such as `Rajab` | the ISO names |
| Hijrah dates | the Umm al-Qura calendar's month lengths; throws outside AH 1300 to 1600 | an algorithm; up to two days off; accepts dates outside those years |

All are size S except `ofLocale` (M) and Hijrah month names (S to M).

### Hijrah dates, measured

`HijrahDate.from` was printed for every day from 1800 to 2199 on OpenJDK 25 and by a built program, 2026-12-11. `tests/status/TimeHijrah.java` keeps one date of each kind.

| Days | Compared | Different | Two days behind | One day behind | One day ahead |
| --- | --- | --- | --- | --- | --- |
| All the JVM supports (1882-11-12 to 2174-11-25) | 106,665 | 42,397 | 639 | 32,708 | 8,420 |
| 2000 to 2039 | 14,610 | 7,350 | 349 | 6,425 | 480 |

## What is given up

A program that formats or computes with these calendars beyond the tested paths can print something the JVM would not, without an error. The status page says so in its row.

## What would reopen it

- A user's program, or a library in the survey, that needs one of them.
- The 1.0 rule that every status row is "supported" or "not planned" (decision 0042): at that point this row is either finished or moved to "not planned" with the calendars refused by name.

## Amendment, 2026-12-11

An eighth item belongs with the seven, as a missing member and not a difference: `AbstractChronology.resolveDate`. Parsing a date through a chronology that is not built in needs it, and gives a build finding. It is left unbuilt under the same allowance, and the row stays partial.

**Amended 2026-12-11 (issue 182).** The eighth item is closed: `AbstractChronology.resolveDate` is built, with the other 38 missing `java.time` members, so that parse no longer gives a build finding. The seven differences in behaviour remain the pinned allowance.

**Amended 2026-12-19 (issue 481, decision 0163).** The Hijrah calendar is refused, at build time by class and at run time by name, so its four rows no longer apply. The pinned allowance is the other three differences: `WeekFields` on Thai Buddhist and Minguo dates, `Chronology.ofLocale`, and parsing Thai Buddhist values outside ISO's ranges.
