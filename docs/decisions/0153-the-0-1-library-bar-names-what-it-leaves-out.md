# 0153: The 0.1 library bar names the library areas it leaves out

- Status: adopted; superseded in part by [0154](0154-reflective-member-access-is-not-planned.md) (`Annotation` and most of `java.lang.reflect` are not planned, where this record defers them)
- Date: 2026-12-17
- Supersedes: the "Library bar" row of 0060, and the field updater line of 0136

## Decision

Agreed with the owner on 2026-12-17. The 0.1 library bar is every `java.*` member the demand survey finds, except the areas below. Each has a rule in `tests/status/demand-scope.toml`, and `just demand-coverage` counts it as deferred past 0.1 or as not planned.

**Deferred past 0.1.** Each can be added later without a new decision.

| Area | Issue |
| --- | --- |
| `java.util.zip` | #398 |
| `java.util.jar` | #423 |
| Weak, soft and phantom references, `ReferenceQueue`, `WeakHashMap` | #127 |
| Class metadata that is reflection: 14 more `Class` members (`getInterfaces`, `isEnum`, `isRecord`, `getPackage`, `getEnclosingClass`, `asSubclass` and others), `Annotation`, `Package`, `ClassValue` | #50 |
| The three atomic field updater classes | #449 (decision 0156) |
| Any member whose signature names a type in `java.net`, `java.nio.channels`, `java.lang.reflect`, `java.lang.invoke` or `java.lang.foreign` | with that package |
| `ClassLoader.getResources`, `getSystemResources`, which return URLs | #416 |
| `ByteBuffer.allocateDirect` | with `java.nio.channels` |
| `java.sql` | #112 |
| `Module`, `ModuleLayer`, `java.lang.module`, `Class.getModule` | none |
| Scheduled executors | #339 |
| Fork/join | #342 |
| `Phaser`, `CyclicBarrier`, `Exchanger`, `DelayQueue`, `LinkedTransferQueue`, `PriorityBlockingQueue`, `StampedLock`, `DoubleAdder`, the accumulators, `SplittableRandom` | #350 to #353 |
| `ExecutorCompletionService`, `AtomicMarkableReference`, `AtomicStampedReference`, `AbstractOwnableSynchronizer`, `Executors.unconfigurableExecutorService` | #431 |
| `LogManager`, `FileHandler` | #180 |
| `ProcessBuilder`, `Process`, `ProcessHandle`, `Runtime.exec` | #424 |
| `StackWalker` | #425 |
| `BreakIterator`, `Collator`, `Normalizer` | #426 |
| `KeyStore`, `Key` and their exceptions | #427 |
| `SecureRandom` | #430 |
| File watching | #428 |
| ACL and DOS file attributes | #429 |

**Not planned.** These fall under rows the Not Planned table already has, and the scope file lacked a rule for them.

| Members | Row |
| --- | --- |
| `ClassLoader.loadClass`, `getParent` | Loading classes at run time |
| `BasicPermission`, `CodeSource`, `ProtectionDomain`, `RuntimePermission`, `Class.getProtectionDomain`, `AccessController.checkPermission` | `SecurityManager` |
| `System.load`, `loadLibrary`, `mapLibraryName` | JNI (decision 0092) |

**Still in 0.1.** The missing members that remain are tracked by #412 to #415, #417 to #422 and #366: the default file system and path matching, `MessageDigest`, `StreamTokenizer`, `java.io.File` and `FileDescriptor` gaps, `Arrays.compare`, `Character.UnicodeBlock` constants, `Locale.Builder`, `Thread` and `ThreadGroup` members, `Runtime.version` and two `TimeUnit` methods.

The owner also agreed, on 2026-12-17, to two changes from the grouping first chosen. `FileDescriptor` stays in 0.1, because `FileInputStream(FileDescriptor)` and `FileOutputStream(FileDescriptor)` were already in and need it. Members whose signatures name a deferred type leave, because they cannot exist before that package does.

## Why

- The bar of 0060 counted 526 missing members in scope, which is more than 0.1 can add. Most belong to areas that already have an issue after 0.1, or that wait for a package 0060 defers.
- A bar that the release will not meet says nothing about how close the release is.
- The owner chose each area from a grouping of the 526 by library area, with call sites and the number of libraries for each.

## Evidence

Figures for `java.*` in 0.1 scope, 40 libraries, library sources unchanged at `04573ec7` (`scripts/demand_coverage.py` on a build host; the before column is the report committed at that commit).

| Figure | Before | After |
| --- | --- | --- |
| Reference sites that resolve | 99.0% (208,560 / 210,492) | 99.7% (208,560 / 209,023) |
| Classes missing nothing | 97.0% (19,873 / 20,477) | 99.3% (20,335 / 20,477) |
| Distinct members present | 88.3% (4,001 / 4,527) | 97.2% (4,001 / 4,116) |
| Complete libraries | 5 of 40 | 19 of 40 |
| Missing members | 526 (1,932 sites) | 115 (463 sites) |

- The rules move 411 missing members out of scope and no present one: the count of members present is 4,001 on both sides.
- A signature rule was needed because 14 of the members sit in classes that stay in scope and differ from an in-scope overload only by a `URI`, `URL` or channel type, such as `Paths.get(URI)` and `Files.newByteChannel`.
- The grouping, with members and sites for each area, was made from the survey's `members.tsv`. It is not committed; the per-area lists are in the issues named above.

## What is given up

- A program that reads a zip or gzip file, starts another program, holds a weak reference or asks for a `SecureRandom` does not build with 0.1. 0060 has the status page name each area left out with its reason; the rows for these areas are not written yet (#432).
- The count of complete libraries now says less than it did. Fourteen libraries became complete by this change alone, and each may still use an area that is left out: weak reference members are used by up to nine of the 40, and `Class.getInterfaces` by fourteen.
- The 0.1-scope columns before and after this change cannot be compared. The history row carries a note that says so.

## What would reopen it

- An area being added to 0.1 after all: its rule leaves the scope file in the same commit as the library change.
- An area being declined for good, which needs its own record and a Not Planned row.
- A change to the demand survey's library list that brings a new area with no rule into scope, which then needs the same in or out call.
