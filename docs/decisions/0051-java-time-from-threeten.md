# 0051: `java.time` is imported from TeaVM's copy of ThreeTen-Backport

- Status: adopted
- Date: 2026-12-07

## Decision

`java.time` and its `chrono`, `format`, `temporal` and `zone` packages are imported from TeaVM at `96bc6bd` (`classlib/src/main/java/org/threeten/bp/`, TeaVM's copy of ThreeTen-Backport), 81 files, renamed to `java.time`. They replace the six time classes in `jstdlib/`. The JVM stays the oracle: where the copy differed from OpenJDK 25 it was changed, each change settled by a Javadoc sentence, a `javap` shape or a probe in `tests/probes/`.

The first slice carries no zone rules and no locale data. Calls that need them refuse with an exception that names the missing data; `java_time_gaps_name_their_missing_data` pins each message, so the slice that brings the data must delete its line.

## Licence

- Every imported file carries TeaVM's Apache-2.0 header and ThreeTen's BSD-3-Clause header. The importer reads each header and refuses a file whose header is neither licence nor plain comment. `classlib/imported.toml` records `licences` per file, lint requires every BSD-3-Clause notice to be reproduced in `classlib/NOTICE`, and the release's `THIRD-PARTY` points there.
- The owner's word on taking these terms for code that also exists in OpenJDK under GPLv2 with the Classpath exception (2026-12-07): "this is kind of a...dual license almost, and we're taking the more favorable one. I think that's okay." It is on the list of licence calls to revisit before general availability.
- A file split out of an imported one is recorded as `[[derived]]` (path, the upstream file, its header and licences) and checked by lint like an import. `Chronologies` is the first.

## Provenance of the hand edits

OpenJDK's source was not opened. The published API (Javadoc, `javap` shapes) and probe output are the only JDK sources.

- **Interfaces.** `ChronoLocalDate`, `ChronoLocalDateTime`, `ChronoZonedDateTime`, `ChronoPeriod` and `Chronology` are abstract classes in ThreeTen and interfaces in the JDK. A program compiled against the JDK calls them with `invokeinterface`, and 4 of 40 surveyed libraries do. A script matched all 94 method bodies of those files to their new homes: 55 unchanged in place, 15 moved unchanged, 20 changed only by what the move forced, 4 gone (a constructor and three helpers that became static).
- **The registry's home.** An interface cannot hold private static state, so the chronology registry is in a package-private class of its own, `Chronologies`. That arrangement was chosen for this reason and not taken from the JDK. `AbstractChronology` is the public superclass the JDK's API shows and holds only what its Javadoc lists.
- **New code.** About 560 added lines, listed hunk by hunk with the source that settled each in the implementer's report. The largest are hand-written scanners for `Duration.parse` (121 lines) and `Period.parse` (39), written from the Javadoc of each method.
- **One item was written from recall and replaced.** `Duration.toMillis` was first shaped as the implementer remembered the JDK's. It was rewritten from the Javadoc sentence, with 15 probe cases as fixture lines.

## Evidence

- 26 behaviour fixes in 15 files, each with its probe or Javadoc sentence. Two replace TeaVM's parsers: `Duration.parse` there rejects the digit 9 and misreads fractions, and `Period.parse` rejects the digit 9 and wraps on overflow.
- Fixtures `TimeDates`, `TimeLocal`, `TimeOffsets`, `TimeParsers` and `TimeGaps` match OpenJDK 25 in JIT and both AOT modes. `TimeParsers` feeds each parser 2,500 seeded strings; it found three differences on its first run, and five further seeds at 20,000 strings found none.
- `JapaneseDate` was compared with the JDK on every day from 1872-12-25 to 2100 and on the years near +292278994 under three zones (probe `JapaneseDays`).
- A shape test compares every `java.time` class with the JDK's `javap` output (class or interface, supertypes, modifiers a program can see).
- The corpus check improved: 37 fewer findings, 7 `java.time` classes off the missing-class table. The gateway's time calls still resolve.
- Reviewed three ways: the seeded fixture, the reviewer's read of the new code (which found that the unit letters were matched with `Character.toUpperCase`, accepting U+017F as `S`; fixed and probed over all 65,536 chars), and a second read-only model review whose two remaining leads were refuted by probe.
- Full verify on the final tree: 12 parts pass.

## What is given up

- **Region zones.** `ZoneId.of("Europe/Paris")` and `systemDefault()` on a machine whose zone needs rules refuse. Every `now()` works when `TZ` is `UTC`, `Etc/UTC`, `GMT`, `GMT0` or a `GMT` offset.
- **Locale data.** Text is English (root, `en`, `US`, `GB`); other locales, localized `FormatStyle` patterns, `WeekFields.of(Locale)`, zone names and chronology names in other locales refuse.
- **58 of the JDK's 1,562 public `java.time` members** added after Java 8 are missing.
- **Hijrah dates** are computed and can be up to two days off (measured in decision 0059).
- **`JapaneseDate` at the far edge.** From +292278994-01-01 the JDK's year length and ranges come from an overflow in its legacy calendar and follow no documented rule; ours refuse. On August 17 of current-era years the JDK's `range(YEAR_OF_ERA)` maximum depends on the default zone; ours gives the value the JDK gives at UTC+07:00 and west.
- **Smaller differences**, listed in the implementer's report: the field named in one `plusDays` overflow message, `Chronology.ofLocale` with a `-u-ca-` extension, parsing zone names, and pattern letter `v`.
- Shape differences a program cannot see: a package-private superclass name, `ZoneRules` abstract rather than final, three extra public helper classes in `java.time.format`.

## What would reopen it

- A fidelity or performance failure in the imported code that fixing in place cannot cure.
- A change in the owner's licence position before general availability.
