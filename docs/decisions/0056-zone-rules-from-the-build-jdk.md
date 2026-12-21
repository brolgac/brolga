# 0056: Zone rules are a table generated from the build JDK

- Status: superseded by 0074 (the zone table is generated from the IANA time zone database, and no generator starts a JVM)
- Date: 2026-12-07

## Decision

`ZoneId.of("Europe/Paris")` and every other region zone work from a table the runtime carries. `scripts/tz_tables.py` runs `scripts/tz_tables/TzDump.java` on the build JDK, which asks the public API for every zone's `ZoneRules` and keeps each one's documented serialized form. The table is committed gzip-compressed at `crates/brolga-rt/data/tzdb.bin.gz` (version 2026f: 604 zone IDs, 349 distinct rule sets, 101,523 bytes, 39 KB compressed). `crates/brolga-rt/build.rs` unpacks it; `java.time.zone.TzdbZoneRulesProvider` reads it.

The default zone comes from `TZ`, then `/etc/timezone`, then the `/etc/localtime` link, then a match of that file's contents against the zoneinfo folder, as probes on the JVM showed (`tests/probes/DefaultZone.sh`).

## Why not the system's zone files

Reading TZif files from `/usr/share/zoneinfo` was measured against the JVM first and does not reproduce it: 120 zone IDs the JDK has were missing, 105 zones differed in offsets and 54 in daylight-saving flags, over 2,337,954 sampled points. The JDK compiles its own rules from the tz source, and the JVM is the oracle.

## Licence

- The table is the output of running the JDK and calling its public API; no JDK source or data file is copied. The layout read is the one the Java SE "Serialized Form" page publishes for `java.time.zone.Ser`, and the reader was written from that page. Two points the page leaves open were settled on the table itself (`tests/probes/ZoneTableLayout.py`): the offset arrays number transitions plus one, and the last rules carry no type byte.
- The underlying tz database is in the public domain.
- The owner's ruling (2026-12-07): "The table seems fine to generate that way, but log it as a license decision call in case we need to revisit." It is on the list of licence calls to review before general availability.
- The build gains one build-only dependency, `flate2` 1.1.11 (MIT OR Apache-2.0, pure-Rust backend), which does not ship in any binary.

## Evidence

- Fixture `TimeZones` checksums every zone's offsets, standard offsets, savings and next and previous transitions monthly from 1900 to 2100 and on each side of every transition, plus 15 zones' full rules, gaps, overlaps and parsing. It matched the JVM on its first run except `ZoneId.SHORT_IDS`, where ThreeTen mapped `EST`, `MST` and `HST` to offsets and the JDK maps them to regions; fixed.
- Fixture `TimeDefaultZone`: 58 `TZ` cases run everywhere; 28 `/etc/localtime` cases run inside `bwrap`, because the JVM oracle reads the host's files. Where `bwrap` cannot run, the test prints a `SKIP bwrap:` line that `just verify` counts as it counts gateway skips.
- Cost by program, release build: hello unchanged in size and symbols; a program using dates without zones 64 bytes smaller; a program calling `ZoneId.of("Europe/Paris")` 778 KB larger (the table and the rule code). The runtime natives hold no panic, so they add no string to programs that never look up a region.
- `just verify` has a `tz-tables` part (about 1 s) that regenerates the table and compares bytes; on a JDK with a different tz version it reports SKIP naming both versions.
- Under GC stress and ASan the region fixture checks every hundredth zone (17 s and 12.5 s); the plain run checks all 604.
- Full verify: 13 parts pass.

## What is given up

- The zone data is as old as the committed table. A new tz release needs a JDK that carries it and a rerun of the script.
- `TZDIR`, the `user.timezone` property and `TimeZone.setDefault` are not honoured. Logging timestamps still use the host's offset.
- Programs that look up a region pay 778 KB.

## What would reopen it

- A requirement to follow the host's tz data without a rebuild.
- A change in the owner's licence position.
