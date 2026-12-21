# 0067: `SimpleDateFormat` is written on `Calendar`; `DateFormat` and `DateFormatSymbols` are imported

- Status: adopted
- Date: 2026-12-08

## Decision

`java.text.DateFormat` and `DateFormatSymbols` are imported from TeaVM with visible edits. `SimpleDateFormat` is written for this project. Formatting and parsing go through `Calendar` (decision 0066), so the cutover, lenient fields and zones are the ones already matched.

Symbols and style patterns exist for `Locale.ROOT`, `en` and `en-US`, in all four date and time styles. The 24 style patterns, the root era names and the local pattern characters were read from the build JDK's public API by a probe and entered by hand; month, weekday and zone names reuse the existing tables.

## Evidence

- TeaVM's pattern parser and element classes (1,238 lines) fail nine documented behaviours, each now a row of the fixture: invalid pattern letters dropped silently, an unterminated quote accepted, `Y` mapped to the calendar year, `yy` not truncated on output, `yy` parsing capped at two digits, the two-digit-year window ignoring `set2DigitYearStart`, numeric widths capped per field, `isLenient` never read, and `parse(String)` returning null for a failure at index 0. Fixing them would replace all of it. Its symbol data also comes from TeaVM's build-time metadata generator, which does not exist here.
- Fixture `TextDateFormats` matches OpenJDK 25.0.5.1 in every mode (20 s under GC stress): a grid of patterns by inputs including malformed ones, printing the parse position and error index for each. Every rule converged within three probe rounds; no JVM behaviour is left unmatched inside the supported locales.
- Demand coverage, 0.1 scope: call sites 98.5% to 98.6%; commons-cli becomes the fifth library with nothing missing. `SimpleDateFormat` is called by 15 of the 40 surveyed libraries.
- Cost, stripped: Hello unchanged at 1,012,936 bytes. A program formatting one date with `yyyy-MM-dd` is 3,500,072 bytes, 176 KB over one that prints a `Date`.

## What is given up

- Locales other than `Locale.ROOT`, `en` and `en-US` throw `UnsupportedOperationException`, as zone and calendar names do (decisions 0062, 0066). `z` names in `Locale.ROOT` throw too.
- `formatToCharacterIterator`, `applyLocalizedPattern` and `toLocalizedPattern` throw `UnsupportedOperationException`.
- `getNumberFormat`, `setNumberFormat` and the protected `numberFormat` field are absent; digits are written directly.
- Every program that creates a `Date` links the English zone-name table, because `Date.toString` reaches `TimeZone.getDisplayName`. This predates this change (decision 0062) and is not addressed here.

## Licence

`SimpleDateFormat` is original work from the API documentation and probe output. The hand-entered values are CLDR data as the JDK's public API returns it, each compared with the JVM in the fixture. Logged in the licence table; issue 71 replaces this source with the CLDR files before 0.1.

## What would reopen it

- A surveyed library that needs another locale, `formatToCharacterIterator` or a `NumberFormat` hook.
- Issue 71, which changes where the symbol data comes from.
