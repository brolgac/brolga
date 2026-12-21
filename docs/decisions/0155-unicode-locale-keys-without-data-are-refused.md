# 0155: Unicode locale keys the build has no data for are refused

- Status: adopted by the owner on 2026-12-18
- Date: 2026-12-18
- Kind of never: not a "never". Use a locale without the key, such as `en-GB` in place of `en-US-u-rg-gbzzzz`, or a JVM, until the key's data exists.

## Decision

`Locale` keeps its BCP 47 extensions, as OpenJDK 25 does (#98). A service whose result depends on one of the Unicode keys `rg`, `nu`, `ca`, `cu`, `tz` or `fw`, and which has no data for it, throws `UnsupportedOperationException` naming the locale (#135).

| Key | Refused at |
| --- | --- |
| `rg` | localized date and time patterns, week fields, currency selection |
| `nu` | number formatting data, `Scanner` separators (`latn` is the base locale and allowed; `thai` keeps the probed `Scanner` separators) |
| `ca` | calendar and chronology selection; the legacy `ja_JP_JP` locale keeps the Japanese chronology it already had |
| `cu` | currency selection |
| `tz` | legacy calendar selection |
| `fw` | week fields, and week letters in a `SimpleDateFormat` pattern |

A service the key does not change on the JVM keeps working. Modern ISO dates with `nu`, `ca`, `cu`, `tz` or `fw`, and number formatting with `rg`, `ca`, `cu`, `tz` or `fw`, match OpenJDK 25.

## Context

With extensions kept but ignored, `en-US-u-rg-gbzzzz` printed the US short date `3/11/24` where the JVM prints `11/03/2024`, and `nu-arab` printed ASCII digits. Each such answer is silently wrong. Decisions 0151 and 0152 refuse missing locale data in the same way.

## Options

| Option | Why not, or why |
| --- | --- |
| Refuse all six keys for 0.1 | Chosen by the owner. No silent difference |
| Support `rg`, `cu`, `tz` and `fw` from existing tables, refuse `nu` and `ca` | Sizes S to M each; `rg` moved to #450 |
| Drop extensions, as before #98 | `equals`, `hashCode` and `toLanguageTag` differ from the JVM |

## Evidence

- A JVM probe on OpenJDK 25, at UTC with `en-US` as the base, measured short modern and legacy dates, localized time, a week pattern, number and currency formatting, number parsing, `Scanner.nextDouble` and `Chronology.ofLocale` for each key. `hc`, `cf`, `ms`, `co`, `kk`, `va` and `sd` changed none of them.
- `tests/fixtures/LocaleKeyServices.java` holds the refused and the unaffected calls; `tests/fixtures/LocaleExtensionIdentity.java` holds identity, canonical order, hash codes and stripping. Both pass in all three modes against OpenJDK 25.
- A program with no `Locale` builds to the same bytes as the branch point. A program that uses `Locale` without extensions has the same file size and 2,432 more bytes of `.text`.
- The compile-time budget moved by at most +2.6% (nbody-1).

## What is given up

A program that needs a regional override, another numbering system, calendar, currency, time zone or first day of week gets an exception where the JVM gives a result. Collation and other locale services outside the probe were not measured.

## What would reopen it

A real program that needs one of the keys, `rg` first (#450), or verified data for a key.
