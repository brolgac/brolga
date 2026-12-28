# 0062: `java.util.Date` and `TimeZone` are written on `java.time`, with one stored default zone

- Status: adopted
- Date: 2026-12-08

## Decision

`java.util.Date` and `java.util.TimeZone` are written for this project on top of `java.time`. They are not imported from TeaVM. A region `TimeZone` computes from the numbers of the zone table (`brolga.internal.ZoneData`), and `Date` is a millisecond instant read in the default zone.

The default zone is stored once, as a `TimeZone`. `ZoneId.systemDefault()` is `TimeZone.getDefault().toZoneId()`, so `TimeZone.setDefault` changes both.

The built-in zone table is read through `brolga.internal.ZoneTable`, which `TzdbZoneRulesProvider`, `TimeZone` and the default-zone lookup share. The provider makes `ZoneRules` from the numbers. A program links `java.time` for a `TimeZone` or a `Date` only where it asks for one of its types, as with `toZoneId` (#907). `TimeZone` does not ask `ZoneRulesProvider`, because on the JVM `TimeZone.getTimeZone` ignores class path zone providers and does not load them (decision 0056 predates this and names `TzdbZoneRulesProvider` as the reader).

English display names come from a table that `scripts/tz_tables.py` generates by running the build JDK's public API.

Five differences from the JVM are a pinned allowance and are not matched.

## Evidence

- TeaVM's `TDate` at the pinned commit has no Java body for its calendar methods: each calls JavaScript's `Date` or a C runtime import. Its `TTimeZone` rests on TeaVM's own zone database and stores its default apart from `ZoneId`'s. Importing either means replacing every body or carrying a second zone database (host coupling, the reason AGENTS.md names).
- Each behaviour was settled by a probe on OpenJDK 25.0.5.1, kept in fixtures `UtilDates` and `UtilTimeZones`: every available ID's offsets from 1850 to 2099, names, daylight saving facts and `toZoneId`; `Date` fields, setters and `toString` from 1500 to 2200; a 28,440-point grid around the Julian cutover; gaps and overlaps. The test runs under `TZ` of Los Angeles, Paris and `PST` in all modes.
- `TimeZone` has JDK 25's public members exactly (`scripts/stdlib_api.py`).
- Demand coverage, release scope: call sites 96.81% to 96.95%.
- Without `java.time` (#907, release compiler, stripped bytes on x86-64 Linux): `TimeZone.getDefault().getID()` takes 1,488,464 where it took 2,296,144, and `println(new Date())` 1,549,904 where it took 2,390,352. The fixture `UtilZoneWalk` compares every ID with the JVM from 1850 to 2150, and `UtilZoneShift` compares moved zones on both sides of every change through 2099.
- Cost when it was written, stripped bytes on the build host: a program that calls `LocalDate.now()` grows by 36,912 (1.2%), because `now()` goes through `TimeZone.getDefault()`. Hello is unchanged byte for byte. The names table is in neither program.

## The pinned differences

| Difference | Why not matched |
| --- | --- |
| After 2100, Gaza and Hebron change clocks on the last Saturday of March and October on the JVM; the zone rules say the Saturday on or after the 24th | needs per-zone data for two zones past 2100 |
| After 2100, Windhoek is at its raw offset on the JVM where its rules say one hour more | no rule from `ZoneRules` separates it from Casablanca, which follows its rules |
| In the years 292,278,993 and 292,278,994 the JVM's daylight saving is wrong in ways that differ by hemisphere | arithmetic at the end of the `long` range |
| After `setRawOffset`, `roll` of the hour on a day when the clocks change can give another hour | no rule found by probe |
| `TZ` with an offset under a minute: the JVM's default `TimeZone` ID is `GMT` or `GMT+00:00` depending on the current second | depends on the clock |

## What is given up

- `Date.parse`, `Date(String)` and `toLocaleString` (no surveyed library calls them), `SimpleTimeZone` (one library), and display names outside English, which throw `UnsupportedOperationException`.
- `TimeZone.hashCode` and `toString` differ from the JVM's.
- `getAvailableIDs()` returns the three-letter IDs sorted; the JVM's order changes from run to run.

## Licence

The classes are original work derived from the API documentation and from probe output. The display name table holds strings the JDK's public API returns (CLDR data) and is generated the same way as the zone tables. Logged in the licence table for review before general availability.

## What would reopen it

- A surveyed library that needs `Date.parse`, `SimpleTimeZone` or non-English names.
- A program whose output depends on one of the five pinned differences.
- `TimeZone` and `ZoneRules` disagreeing where the documentation says they agree (fixture `UtilZoneWalk`).
