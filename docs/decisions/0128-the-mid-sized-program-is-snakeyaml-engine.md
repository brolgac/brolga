# 0128: The mid-sized real program is snakeyaml-engine, and the compile budget is re-recorded on it

- Status: adopted
- Date: 2026-12-14

## Decision

snakeyaml-engine at a pinned commit (Apache-2.0, fetched and not copied) is the mid-sized real program of the suite. It replaces the owner's private web gateway in the compile-time budget, the Native Image comparison and the before-and-after benchmark build. It runs only inside the container, through the corpus runner, in four builds: optimized, unoptimized, as a JIT run, and with a collection on every allocation. The budget for `i9-13900HX` is re-recorded on it. The two rented CPUs keep their other entries and are marked as needing a new record, so the budget part fails there until one is made.

commonmark-java was the fallback and was not needed.

## Context

Issue 272. The gateway's sources are private, so every part that used them skipped for anyone but the owner, and the tree named a private project (decision 0122). The hazard was losing the only program of that size before a replacement ran, so the replacement was built and measured first, and nothing was removed until it passed.

## Evidence

- A driver written here loads, composes and dumps YAML and matches the JVM in all four builds. Reachable from it: 215 program classes and 283 library classes, with no finding. One class in the whole program is missing, `java.net.URLDecoder`, which the driver cannot reach and which is out of scope for 0.1 (decision 0060).
- Size beside the gateway program the budget used, same host and core: 12 times the reachable program classes (215 against 18) and 3.3 times the compile instructions (21.48 G against 6.56 G). The split between phases matches: optimizing and code generation are 77% of the compile against the gateway's 72%.
- The old budget was run on the tree before any change to it and passed (hello -1.2%, gateway -0.3%, exp4j -0.3%, nbody-1 -0.4%, `perf stat instructions:u`). So the new record starts from a tree inside the old budget, and no regression between the last gateway record (2026-12-13) and this one is hidden.
- Native Image, same machine and pinned image as the 2026-12-06 table:

| Setting | Build wall s | Build CPU s | Run median ms | Run peak MB |
| --- | ---: | ---: | ---: | ---: |
| JVM | | | 1441.8 | 83 |
| `brolgac` | 3.01 | 2.99 | 680.0 | 20 |
| Native Image | 17.75 | 339.50 | 328.1 | 59 |
| Native Image, quick build | 14.12 | 257.08 | 358.4 | 59 |

- The build is 5.9 times faster than Native Image by wall time and over 100 times by CPU time, which keeps principle 2's line of twice as fast.
- **Native Image runs this program about twice as fast as `brolgac`.** On the gateway loop `brolgac` was ahead. A profile of the loop puts about 20% of the instructions in the regular-expression engine (close to half of that in creating a `Matcher`), 13.5% in interface dispatch and 10% in the collector. Issue 288 holds the first of these.
- The three extra builds add about 1.2 s to the corpus-run part (60.6 s to 61.8 s alone).

## What is given up

- The fourth program's budget history. Records before 2026-12-14 name the gateway and are not comparable.
- The only program in the suite with nullness annotations in the style of an application. The annotation fixtures remain.
- The stressed run uses a tenth of the generated document, to fit the part's time.
- It is Java 11 code: no records, sealed types, pattern switches or `java.time`. Fixtures cover those.

## What would reopen it

A public program that stands for application code better than a YAML library does, of similar size and under a licence that allows fetching it.
