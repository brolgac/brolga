# 0074: Library data tables are generated from CLDR and tzdata files, not through a JDK

- Status: adopted
- Date: 2026-12-08

## Decision

Every data table in the class library is generated from pinned upstream archives: Unicode CLDR 47 and the IANA time zone database 2026f, the releases the target JDK ships. No generator starts a JVM or reads a table an earlier generator wrote. This replaces the generators of decisions 0062, 0066 and 0067, which ran the build JDK's public API.

Among the scripts that produce these tables, `scripts/data_fetch.py` is the only one that uses the network (`corpus_fetch.py` fetches its own inputs and is outside this decision; since 2026-12-09 `data_fetch.py` also downloads the Unicode Character Database files that `unicode_tables.py` reads, each pinned by sha256). It downloads both archives into a cache outside the checkout and checks their sha256. The generators run offline. `just verify` checks the committed tables against generator output in three parts (`tz-tables`, `week-tables`, `text-tables`), which report SKIP when the cache is absent.

Where the JVM departs from what the upstream data and stated rules give, the departure is a row in `scripts/data/jdk_departures.toml` with a reason and a kind (`jdk-rule` or `jdk-defect`). The file is capped at 60 rows. Two other inputs come from probing the JVM and are named in that file's header: the row order of `getZoneStrings` and 13 `SystemV` zone lines written for this project.

The JVM stays the oracle in fixtures.

## Evidence

- The compiled zone table equals the one the JDK-based generator wrote: 604 IDs, 101,523 bytes, the same sha256. The four zone-name classes and `WeekRules` differ in their header comments only. Text and number tables agree after comments and spacing are removed.
- An independent review regenerated every table from the cached archives and matched the committed files byte for byte.
- The departures file holds 28 rows: 22 zones that show another zone's names (13 of them `SystemV`), 1 parse target, 3 IDs the JVM leaves out, 2 values.
- 13 programs, one or more per table, keep their stripped size.
- The tzdata compiler is written from the `zic` documentation. It stops on rule shapes the encoding does not handle; each guard was fed an input that trips it.
- `just verify` passes.

## What is given up

- A new JDK target needs the matching CLDR and tzdata releases pinned and the departures re-probed.
- Verification on a machine without the cache skips three parts.
- Five rows copy a JVM name that is wrong for the place (`Asia/Yangon` shows "Cocos Islands Time"). They are marked `jdk-defect` so they can be dropped together.

## Licence

CLDR data is under the Unicode License v3. Its text ships as `jstdlib/LICENSE-UNICODE`, and `jstdlib/NOTICE` and `classlib/NOTICE` name the files that hold the data. The time zone database is in the public domain. A departure row stores a pointer to another zone or one short value, never a table read out of a JDK. Logged in the licence table.

## What would reopen it

- The departures file reaching its cap, which would mean the rules no longer explain the JVM.
- A decision not to match the JVM's defects.
