# 0042: After Java 25, the next target is Java 28

- Status: adopted
- Date: 2026-12-06

## Decision

The compiler targets `javac` 25 until it has caught up with Java 25. The next target after that is Java 28, including while 28 is still pre-release. Java 26 and 27 are not targets of their own.

The owner, 2026-12-06: "I think once we've fully caught up to Java 25 we should target Java 28 next, even if it's pre-release."

"Fully caught up" is defined, confirmed by the owner the same day: the status page has no "missing" row for a Java 25 language feature or class-file construct, and the `jtreg` run required before the open-source phase is done. It does not mean the whole Java 25 library.

Some things are out of scope for good, such as `SecurityManager` and AWT. Those are "not planned" rows, and they do not hold the target back. The owner's rule for the 1.0 release is wider than the trigger above: by then every row on the status page is either "supported" or "not planned".

## Evidence

Read on 2026-12-06 from Oracle's "significant changes" pages for 26 and 27 and from search results about 28. openjdk.org refused automated fetches, so the 28 list is second-hand and some sources disagree on status.

- **26 and 27 add little for this compiler.** Their language and library items are previews carried forward (primitive types in patterns, lazy constants, structured concurrency), the Vector API incubator, and HotSpot work.
- **28 changes what an object is.** Value Objects (JEP 401, preview) removes identity from value classes, so `==` compares contents and flattening is allowed; with the preview on, the primitive wrappers become value classes. Strict Field Initialization in the JVM (JEP 539, preview) is known here by title only.
- **Both meet work already done here.** Decision 0038 removes temporaries, the games objective lists flattening as its largest item, decision 0040 declined a case that exists only because boxed values have identity, and decision 0035 proves field initialization premise by premise.
- **28 also moves the comparison.** Ahead-of-Time Code Compilation (JEP 544) stores compiled code in the JVM's cache, and compact object headers became the default in 27. Published comparisons need rerunning against 28.
- **macOS on x64 is deprecated for removal in 28** (JEP 541), so a macOS port need only target aarch64.

## Given up

- Support for 26 and 27 as releases. Class files from their `javac` are refused with a finding that names the remedy, `javac --release 25` (decision 0111).
- A stable target. Preview features change between releases, and a pre-release JDK changes between builds. The oracle for the differential tests moves with it.

## What would reopen it

- JEP 401 or 539 slipping out of 28, or changing shape in a later preview.
- A Java 27 probe (queued as research) showing that 27 costs almost nothing to support beside 25.
- A user who needs 26 or 27.
