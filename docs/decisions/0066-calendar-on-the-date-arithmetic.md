# 0066: `Calendar` and `GregorianCalendar` on `Date`'s arithmetic, with a pinned allowance

- Status: adopted
- Date: 2026-12-08

## Decision

`java.util.Calendar` and `GregorianCalendar` are written for this project on `LegacyCalendar`, the Julian and Gregorian arithmetic `Date` already uses (decision 0062), so the two agree by construction. They are not imported from TeaVM. `Calendar.getInstance` returns a `GregorianCalendar`.

Week rules (first day of week, minimal days in the first week) come from a table per region, `jdk.internal.brolga.WeekRules`, that `scripts/week_tables.py` generates by running the build JDK's public API. `just verify` checks the table. `WeekFields.of(Locale)` reads the same table, which makes the week-based-year pattern letters work.

The work was time-boxed under principle 9. What stays unsupported is listed below and named on the status page.

## Evidence

- TeaVM's `TGregorianCalendar` (933 lines, a port of Apache Harmony) takes week data from TeaVM's build-time metadata generator, which does not exist here (host coupling), and carries its own Julian arithmetic; about 600 lines would be replaced to share one arithmetic with `Date`. It also lacks `getDisplayName`, `getWeekYear`, `setWeekDate` and `toInstant`, which surveyed libraries call.
- Every rule was settled by a probe on OpenJDK 25.0.5.1 kept in fixture `UtilCalendars`: field resolution by set order, lazy recomputation, `add` against `roll`, strict checks, week numbers over first days and minimal days, the cutover month, gaps and overlaps. The fixture matches the JVM under `TZ` of Los Angeles, Paris and `PST`: 905,284 lines per zone.
- `Date`'s deprecated setters and getters agree with `Calendar` from 1500 to 1700; a probe before any code found 0 mismatches over 6,327 points.
- `ZONE_OFFSET` matched in 6.47 million probe checks.
- Week rules depend on the region alone: 0 of 567 locales differ from the bare region.
- Demand coverage, 0.1 scope, measured on the branch's base: call sites 97.2% to 97.5%; on main `043803a`, 98.2% to 98.5%. `GregorianCalendar` (7 libraries) and `Calendar` (4) leave the corpus list of missing classes.
- Cost: Hello keeps its size. A program calling `Calendar.getInstance().get(Calendar.YEAR)` is 3,262,360 bytes stripped, 61 KB less than one that prints a `Date`.

## The allowance

| Unsupported | Behaviour |
| --- | --- |
| `setGregorianChange` to a date other than the default, `Long.MIN_VALUE` or `Long.MAX_VALUE` | `UnsupportedOperationException` |
| Locales the JDK gives another calendar (`th-TH`, `ja-JP-JP`) | `getInstance` throws `UnsupportedOperationException` |
| Unicode locale extensions `-u-ca-`, `-u-fw-`, `-u-rg-` | dropped by `Locale`; the calendar is Gregorian |
| `Calendar.Builder`, `getAvailableCalendarTypes`, `GregorianCalendar.from`, `toZonedDateTime` | missing; no surveyed library calls them |
| Display names outside `en` and `en-US` | `UnsupportedOperationException` |
| `toString`, `hashCode` | differ from the JVM |

Four JVM behaviours did not converge in three probe rounds and are not matched:

- The maximum `WEEK_OF_MONTH` in October 1582: the JVM's answer depends on the day it is asked on.
- `getWeeksInWeekYear` in BC years: the JVM can throw `IllegalArgumentException: invalid dayOfWeek: 0`.
- `roll(WEEK_OF_YEAR)` from a day that belongs to the neighbouring week year: no rule fits; `+1` and `+2` can land on the same day. Days inside their own week year match on all 28,126 probed days.
- `roll(YEAR)` below 1 BC: both sides overflow, differently.

## Licence

The classes are original work derived from the API documentation and from probe output. `WeekRules` holds values the JDK's public API returns (CLDR data), generated like the zone tables. Logged in the licence table for review before general availability.

## What would reopen it

- A surveyed library that needs a listed gap, most likely `Calendar.Builder` or another cutover date.
- A program whose output depends on one of the four unmatched behaviours.
